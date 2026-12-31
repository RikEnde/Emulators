# Acorn Electron emulator

An Acorn Electron emulator being built in Kotlin, with tools to write programs
for it on the host. It has three modules:

- `electron`: the ULA, memory map, machine clock, and a headless `ElectronMachine`
  that boots the real OS and BASIC ROMs, with the Plus 1 and Plus 3 expansions.
- `host`: runs an Electron in real time without a window: the emulation thread,
  sound, typing, tape, disc and state files, the options and headless runs.
- `desktop`: the window (Swing) around `host`, with menus, the keyboard and the
  debugger.

The 6502, the debugger window, the editor debugging server and the devkit are
shared with the other emulators and live in [`../common`](../common/README.md).

The OS and BASIC ROMs are included (see [ROMs](#roms)), so it runs straight
after cloning, and so are the ROMs for the Plus 1 and Plus 3. So are some
cassettes, including the Electron's Introductory Cassette (see [Tapes](#tapes)),
and the Plus 3's Welcome disc (see [Models](#models)).

## Run it

```sh
./run.sh
```

`run.sh` builds the emulator if needed and passes options straight through, for
example `./run.sh --scale 2` or `./run.sh --type "PRINT 6*7\n"`. It needs a JDK
17 or newer and uses `$JAVA_HOME`, else `.tools/jdk`, else `java` on the PATH.

Through Gradle instead:

```sh
../gradlew :desktop:run --args="--scale 2"
```

Or build a standalone jar and run it with any JDK 17+. The OS and BASIC ROMs
are built into the jar, so it runs from any directory:

```sh
JAVA_HOME="$PWD/.tools/jdk" ../gradlew :desktop:fatJar
java -jar desktop/build/libs/acorn-electron.jar
```

### Standalone app

To get an app that needs neither Gradle nor an installed Java, build it with
`jpackage`. It bundles a trimmed Java runtime (about 80 MB in all) and the
cassettes in `tapes/`, and Insert Tape opens on those:

```sh
JAVA_HOME="$PWD/.tools/jdk" ../gradlew :desktop:packageApp   # desktop/build/jpackage/app-image/Acorn Electron.app
JAVA_HOME="$PWD/.tools/jdk" ../gradlew :desktop:packageDmg   # desktop/build/jpackage/dmg/Acorn Electron-1.0.0.dmg
```

`jpackage` comes with JDK 17+, and the tasks use the JDK that runs Gradle. It
only builds for the OS it runs on. On Windows and Linux, `packageApp` makes a
folder holding the launcher. `packageDmg` is macOS only. There are no tasks yet for
`jpackage`'s `exe`/`msi` or `deb`/`rpm` installers. The app isn't signed with a Developer ID,
so macOS blocks it the first time: right-click it and choose Open. Options work
too, for example `"Acorn Electron.app/Contents/MacOS/Acorn Electron" --scale 2`.

Options:

```
--model NAME        electron, plus1, plus3 or plus1+3: the Electron alone, or
                    with a Plus 1, a Plus 3 or both (default: electron)
--roms DIR          Directory with the ROMs (default: built in): os.rom and
                    basic.rom; plus1.rom for the Plus 1, adfs.rom for the Plus 3
--scale 1|2|3       Window size; 1 is 640 x 512 (default: 1)
--no-sound          Disable audio output
--tape FILE         Put a UEF cassette image in the recorder; a BASIC (.bas) or
                    assembler (.asm) source is built onto a tape first
--run FILE          Put FILE in the recorder as --tape does, load and run its
                    program, with fast loading on
--disc FILE         Put an ADFS disc image (.adf, or .adl for double-sided) in
                    the Plus 3's drive 0
--disc1 FILE        Put an ADFS disc image in drive 1
--boot              Press SHIFT+BREAK once the machine has started, to boot the
                    disc in drive 0
--cartridge FILE    Put a ROM cartridge image in the Plus 1's front slot; a
                    second --cartridge goes in the rear slot
--printer FILE      Add what is sent to the Plus 1's printer port to FILE
--type TEXT         Type TEXT after boot; \n starts a new line
--screenshot FILE   Save a PNG of the window, then exit
--disassemble A-B   Run without a window, then print the machine code from hex address
                    A to B, as in --disassemble D940-D9FF; with --screenshot, the
                    picture comes from the same run
--origin ADDR       Number the listing from hex ADDR, for code that is copied there to run
--frames N          Frames to run before the screenshot or listing (default: 150)
--break ADDR        Stop at hex ADDR and open the debugger; repeat for more. Without
                    a window (with --disassemble), the run ends there instead and
                    the registers are printed before the listing
--debug-port N      Let an editor debug .asm sources over the Debug Adapter Protocol
                    on port N of this computer; 0 picks a free one
```

`--disassemble` lists memory as the CPU sees it after the run (RAM, the paged
ROM or the OS), reading it without side effects. Run a program first with
`--type`, and raise `--frames` for one that loads from tape. Addresses take an
optional `$`, `&` or `0x`. The listing uses `$` hex, marks undocumented opcodes
with `*`:

```sh
./run.sh --disassemble FFE3-FFF9
FFE3  C9 0D     CMP #$0D
FFE5  D0 07     BNE $FFEE
...
FFEE  6C 0E 02  JMP ($020E)
```

The disassembler itself is `Disassembler.kt` in the shared `cpu:6502` module.
It knows no machine: it reads through a side-effect-free `peek` and can take a
function that names addresses, so a front end can show `JSR OSWRCH`.

With `--break`, a headless run stops as soon as the CPU is about to execute
that address; `--frames` is then the most it runs. For example, to see Elite's
entry point once its loaders have done their work (Elite isn't in the
repository; this assumes a copy of the UEF in `tapes/`):

```sh
./run.sh --tape tapes/elite-electron-ib-superior.uef --type 'CHAIN ""\n' \
    --frames 30000 --break 3FB6 --disassemble 3FB6-3FC0
Breakpoint at 3FB6: PC=3FB6 A=3F X=FF Y=00 SP=FF P=21 nv-bdizC
3FB6  A2 FF     LDX #$FF
...
```

### Writing programs

Write BBC BASIC in a `.bas` file or 6502 assembler in a `.asm` file, and run it
on the emulated Electron in one step:

```sh
./run.sh --run programs/hello.bas
./run.sh --run programs/greeting.asm
```

`--run` builds the source onto a tape, puts it in the recorder, turns Fast
Loading on and types the command that loads and runs it: `CHAIN"hello"` for
BASIC, or `*LOAD greeting` then `CALL &2000` for machine code. Insert Tape and
`--tape` take sources too. Mistakes are reported with the file and line, as in
`programs/greeting.asm:14: No such label or constant: mesage`.

Machine code from another assembler or compiler runs the same way. A `.bin` file
holds only the code, so give the address it was built for, in hex. The code
starts at its first byte:

```sh
./run.sh --run hello.bin@1D00
```

To make UEF tapes to keep, or to load on another emulator or a real Electron
through a cassette interface, build them with the `devkit` command:

```sh
../gradlew :host:buildPrograms       # programs/NAME.bas or .asm -> programs/build/NAME.uef
```

[`programs/README.md`](programs/README.md) describes the BASIC and assembler
sources, and the devkit's own command line, which puts several programs on one
tape, such as a BASIC loader and the code it loads.

### Debugger

**Debug > Debugger...** (Cmd+D on macOS, Ctrl+Shift+D elsewhere) opens a window
on the running machine. It shows the code around the PC, the registers and
flags, the stack, the breakpoints and a memory dump. While the machine runs they
update ten times a second. When it stops, the code view jumps to the next
instruction to run, marked `▶`.

| Key | Button | |
|---|---|---|
| F5 | Continue | Run until a breakpoint |
| F6 | Pause | Stop at the end of the frame (also Machine > Pause, F9 in the main window) |
| F7 | Step Into | Run one instruction, or take one interrupt |
| F8 | Step Over | Run one instruction; a JSR runs until it returns, and interrupts run to their RTI |
| Shift+F8 | Step Out | Run until the current subroutine or interrupt handler returns |
| F9 | | Toggle the breakpoint on the selected line |

On macOS, hold Fn for the function keys if they control the Mac.

Click a line's left edge, or double-click it, to toggle its breakpoint
(shown `●`). Right-click a line to run to it, or to show the code or memory its
operand names. **Go to** takes a hex address or an OS name such as `OSWRCH`, and
stops the view following the PC until you click **Follow PC** again or the
machine stops. Scroll the memory dump with the mouse wheel. Breakpoints stop the
machine before their instruction runs, and stay set when the window closes.
**Debug > Break into Debugger** pauses the machine and opens the window.

Stepping can stop in the middle of a frame; the screen shows the last whole
frame until the machine finishes the next one. Lines above the PC are found by
decoding forwards from a little way back, so after data they may be wrong; the
lines from the PC on are always right.

### Debugging in IntelliJ and other editors

With `--debug-port`, an editor that speaks the
[Debug Adapter Protocol](https://microsoft.github.io/debug-adapter-protocol/)
can debug an `.asm` source on the Electron: breakpoints in the source, stepping
by line, and the registers, labels and constants when it stops.

To set up IntelliJ, once:

1. Install the LSP4IJ plugin (0.31 or later).
2. In Settings | Build, Execution, Deployment | Debugger | Debug Adapter
   Protocol, add a debug adapter named `Electron`. On its Server tab:
   - Command: `./run.sh --debug-port 0` (0 picks any free port)
   - Log pattern before proceeding:
     `DAP server listening at: ${address}:${port}`
3. On its Mappings tab, add the file name pattern `*.asm`, with language id
   `6502`. Without it, IntelliJ doesn't allow breakpoints in the source.
4. Add a run configuration of the type Debug Adapter Protocol that uses the
   `Electron` adapter. On its Configuration tab:
   - Working directory: the root of this project
   - File: the source to debug, such as `programs/greeting.asm`
   - Debug Mode: Launch
   - DAP parameters: `{"type": "acorn-electron", "request": "launch", "program": "${file}"}`

Then click in the gutter of the source to set a breakpoint, and debug that
configuration. It starts the emulator, builds the source, and loads and runs it
from tape. IntelliJ's Console shows the emulator's own messages; what the program
prints is on the Electron's screen.

Other editors can start `./run.sh --debug-port 4711`, wait for the
`DAP server listening` line, connect to that port and send a `launch`
request with the source as `program`, and `"stopOnEntry": true` to stop at its
first instruction. The emulator doesn't resume or save its state in such a
session.

There is no VS Code support yet. VS Code speaks the protocol, but it only
debugs with debugger types that an installed extension provides, and has no
built-in way to set up another server by hand, as LSP4IJ has. The emulator would
need a small extension that names the debugger, starts or connects to it, and allows
breakpoints in `.asm` files. It would be kept outside this repository, which
has no editor-specific files.

A step runs the whole source line. Calls to code without source, such as the OS,
are stepped over, and interrupts run unseen. The 6502 keeps no record of calls,
so the call stack is a guess from the return addresses on the stack. Evaluate
takes a register, a label, a constant or an address such as `&2010`. Breakpoints
are addresses, so they also stop other code that runs there. BASIC programs can't
be debugged this way, and registers and memory can't be changed.

### Models

The Electron runs alone by default. `--model`, or **Machine > Restart As**, adds
Acorn's two expansions, which plug into the connector at the back:

| `--model` | Machine |
|---|---|
| `electron` | The Electron alone (default) |
| `plus1` | With a Plus 1: two cartridge slots, an analogue joystick port and a printer port |
| `plus3` | With a Plus 3: a 3.5" disc drive with ADFS |
| `plus1+3` | With both |

Restart As starts a fresh machine, as switching it off and on would; the tape
stays in the recorder and the discs stay in their drives. The title bar names
the model. Inserting a disc or cartridge, printing, or the keyboard joystick on a
machine without the expansion offers to restart with it added.

**Plus 3.** The **Disc** menu has two drives, each with Insert Disc...,
New Blank Disc, Save Disc As..., Write Protect and Eject. Images are `.adf`
(one side) or `.adl` (two sides). The title bar shows each drive's disc, and
`[DISC]` while the motor runs. Changes go back to the image file when the motor
stops. To boot the Welcome disc:

```sh
./run.sh --model plus3 --disc discs/welcome.adf --boot
```

ADFS ignores the disc when the machine is switched on, as if F were held down,
and boots only on a later SHIFT+BREAK (Shift+F12); `--boot` presses it two
seconds after start-up. Type `*MOUNT` before saving to a disc you didn't boot,
and `*TAPE` to use the cassette (`--run` types that for you).
[discs/README.md](discs/README.md) has more.

**Plus 1.** The **Plus 1** menu puts a ROM image (8 to 32 KiB, one or two
16 KiB pages) in the front or rear cartridge slot, which restarts the machine as
plugging one in would. **Print to File...** appends whatever is sent to the
printer (`VDU 2`, then `VDU 3` to stop) to a file of your choice, raw: BBC BASIC
ends lines with a carriage return alone. **Joystick from Keys** turns the arrow
keys into joystick 1 and Space into its fire button, shown as `[JOYSTICK]`; the
keys no longer reach the keyboard while it's on. `ADVAL(1)` and `ADVAL(2)` read
the stick (65280 left or up, 32768 centred, 0 right or down) and `ADVAL(0) AND 3`
the fire buttons. The emulated Plus 1 has both joysticks and any position in
between, but the keys only drive joystick 1 to its extremes; the printer is
never busy.

### Save states

The emulator saves the machine when you quit and carries on from there the next
time it starts: the program in memory, the screen mode, the tape in the recorder and
how far it has wound, the discs and the cartridges. A disc inserted from a file
stays in that file and is read from it again, so changes made to it in the
meantime aren't lost. **Machine > Delete Resume State...** deletes that state;
nothing is saved when you quit that time, so the next start is fresh. Starting
with a tape, disc, cartridge, `--type`, `--run` or `--screenshot` also starts
fresh, as does `--model` with a model other than the saved one; the state is
then replaced on quitting.

**Machine > Save State As...** saves the machine to a file you name
(`.elkstate`), and **Load State...** or `--state FILE` carries on from it. Named
states keep their own copies of the discs, so they still work however the disc
files change; a disc loaded from one has no file until **Save Disc As...**.

Save states hold everything except the ROMs. A state saved while a disc command
is running is taken just after it ends. States are tied to the format's version
(`ElectronSnapshot.VERSION`); one from another version isn't loaded, and the
machine starts fresh.

### Keyboard

**Keys > Keyboard Layout** switches between two layouts:

- **Physical** is the default and suits games. Keys map by position, as in MAME,
  so shifted symbols are the Electron's own: Shift+2 is `"`, Shift+' is `*`,
  Shift+; is `+`, Shift+- is `=`, Shift+0 is `@`. On macOS, Java takes letters and
  digits from your host layout and punctuation from the physical key.
- **Natural** suits typing. Each key types the character your own keyboard
  produces, and the title bar shows `[NATURAL]`. Letters still follow CAPS LK. It
  handles one key at a time: the key you pressed last replaces any key still held,
  and games that read several keys at once won't work. A dead key types its symbol
  straight away, and characters the Electron doesn't have do nothing.

The other host keys are the same in both layouts, except that `=` `\` `[` `]` only
stand in for the cursor symbols in Physical:

| Electron | Host |
|---|---|
| CAPS LK / FUNC | Tab or Alt/Option; Shift+Tab toggles caps lock |
| COPY | End; Shift+End is `[`, Ctrl+End is `]` |
| DELETE | Backspace or Delete |
| ESCAPE | Esc |
| BREAK | F12 (Ctrl+F12 hard reset, Shift+F12 autoboot) |
| Cursor keys | Arrows, or `=` `\` `[` `]` for their symbols |

The host Caps Lock key can't be used because Java only reports its toggle state.
As on a real Electron, CAPS LK alone acts as FUNC; SHIFT + CAPS LK toggles caps
lock. The title bar shows `[CAPS]` while it's on, standing in for the LED.

The **Keys** menu has the keys a host keyboard lacks: BREAK, CTRL+BREAK (hard
reset), SHIFT+BREAK (autoboot), COPY, `[`, `]`, CAPS LK, ESCAPE, DELETE, and function keys
f0-f9 (FUNC + digit), plus the layout choice. **FUNC + Next Key** holds FUNC until you press another key,
for FUNC + letter BASIC keyword shortcuts. Menu keys are tapped through the same
typist as pasted text, with modifiers pressed a frame before the last key; the
OS ignores FUNC + digit if both go down in the same frame.

**Help > Keyboard** shows this mapping in the app. F9 pauses. **Edit > Paste as Typing** (Cmd+V on macOS, Ctrl+Shift+V elsewhere)
types the clipboard into the Electron, which is the easiest way to enter a BASIC
listing. It reads the CAPS LK LED to choose Shift for each letter. Characters the
Electron keyboard can't produce are skipped and listed. The machine runs flat out,
without sound, until the text is typed; **Edit > Stop Typing** ends it early.

## Platform independence

The emulator itself, `cpu:6502` and `electron`, lives in `commonMain` source sets and
depends only on the common Kotlin standard library: no Java APIs, operating-system
APIs, threads, UI toolkit, or browser runtime. Both modules declare JVM and
Kotlin/Native macOS, Linux, and Windows targets. There are no JavaScript or Wasm
targets.

JVM is one way to run the same core, not a requirement of its design. The shared
unit tests also run as native executables. Loading test fixtures, ROM files and
tapes lives in `jvmTest`; its JVM file APIs are not production dependencies. The
`desktop` front end and the `debugger` window are JVM-only, because they use Swing,
and so is `dap`, which uses Java's sockets. `host` and `devkit` keep what they can
in common Kotlin (typing and the keyboard; the tokeniser, assembler and tape
writer), but declare only a JVM target, for files, threads and `javax.sound`.

## Build and test

Use a JDK 17 or newer. The Gradle wrapper in the folder above pins Gradle 9.7.0
and verifies its archive checksum; Kotlin is pinned to 2.4.21.

```sh
../gradlew jvmTest                               # the emulator
(cd ../common && ../gradlew jvmTest)             # the shared modules
```

On this development machine, a local JDK is available without a global install:

```sh
JAVA_HOME="$PWD/.tools/jdk" ../gradlew :electron:jvmTest :electron:macosArm64Test
```

The first build downloads Gradle/Kotlin dependencies. Native builds also download
the Kotlin/Native compiler and dependencies; macOS linking requires Xcode.
Tests use checked-in fixtures, ROMs and tapes; they download nothing.

Other native test tasks include `macosX64Test`, `linuxX64Test`, `linuxArm64Test`,
and `mingwX64Test`. Run them on a compatible host; declaring a target does not
mean its tests have been run. JVM and macOS ARM64 are the initial verification
hosts. Native Kotlin libraries can be built with `:cpu:6502:assemble` in
`../common` and `:electron:assemble` here.

## Shared modules

The CPU, the debugger window, the editor debugging server and the devkit are
shared with the BBC Micro emulator. They are in `../common`, and
[its README](../common/README.md) describes them.

## Electron machine

The production code is in `electron/src/commonMain/kotlin/elkslop/electron`.
The ULA is a separate component from the CPU, but it lives in the same module as
the bus and clock: it decides ROM paging, interrupts, display fetches, and when
the CPU may access RAM, so those parts cannot be separated cleanly.

- `ElectronMachine.kt`: owns RAM, ULA, clock, bus, keyboard, and CPU; `step()`,
  `runForTicks()`, `reset()` (BREAK), and `requestNmi()`.
- `ElectronMemoryBus.kt`: address decoding. RAM at 0000-7FFF, paged ROM at
  8000-BFFF (keyboard in pages 8-9, BASIC in 10-11, optional sideways ROMs),
  FC00-FDFF FRED/JIM (unconnected), ULA at FE00-FEFF, OS ROM elsewhere.
- `ElectronClock.kt`: machine time in 2 MHz ticks. ROM runs at 2 MHz; RAM and
  I/O at 1 MHz, with the 1 MHz phase-alignment penalty. In modes 0-3 the CPU
  waits for RAM while the display is fetching.
- `ElectronUla.kt`: the register file (repeated every 16 bytes in page FE).
- `UlaInterrupts.kt`, `UlaVideo.kt`, `UlaPalette.kt`, `UlaSound.kt`,
  `UlaCassette.kt`, `KeyboardMatrix.kt`: one ULA function each.
- `UefTape.kt`: a cassette played from a UEF image.
- `ElectronLabels.kt`: names for the OS entry points, the vectors and the ULA
  registers, for the disassembler and the debugger.
- `ElectronModel.kt`: the four machines `--model` names.
- `Expansion.kt`: what an expansion on the rear connector sees. The bus latches
  each `&FE05` ROM page write for it, ANDs its data with the ULA's on paged ROM
  and `&FC00-&FDFF` reads (the bus is open collector), and the clock ticks it.
- `Plus1.kt`: the Plus 1's Expansion ROM (page 12), cartridge slots (pages 0-3),
  ADC0844 joystick converter, status register and printer port at `&FC70-&FC72`.
- `Plus3.kt`, `Wd1770.kt`, `Disc.kt`: the Plus 3's ADFS ROM (page 4), drive
  latch at `&FCC0` and WD1770 at `&FCC4-&FCC7`, which ADFS polls (its interrupt
  isn't wired), and ADFS disc images at single and double density.

Video renders the last completed frame as 640 x 256 0xRRGGBB pixels via
`ula.video.pixel()`, `copyFrame()` or `copyFrameInto()`. Sound exposes the
speaker's one-bit level, and `ula.sound.startSampling(rate)` resamples it into
audio samples for a host to play. The cassette works on decoded bits through
`CassettePort`, and `UefTape` plays a UEF image through it, moving only while the
motor runs. It records too: while the ULA writes, each bit overwrites the tape
from its position, and `toUef()` turns the tape back into a UEF image (bytes,
carrier and gaps as `&0100`, `&0110` and `&0112` chunks). It reads and writes
plain UEF bytes, so hosts gzip and unpack images themselves. It does not
demodulate analog audio.

`ElectronMachine.saveState` and `restoreState` save and restore the hardware:
CPU, RAM, ULA, Plus 1 and Plus 3, built on `StateWriter` and `StateReader` in
`cpu:core`. `ElectronSnapshot` adds the tape, discs and cartridges and the host's
notes, such as file names, in one byte array, so every host gets the same save
states.

Known simplifications: whole-line 312/313 frames rather than PAL half-line sync;
interrupts are sampled at instruction boundaries; display-end timing is at the
start of the line rather than 24-40 cycles after the last pixel.

`electron` tests cover interrupts, paging, palette wiring, keyboard decoding,
sound period and sampling, interrupt lines, rendering, contention, and each UEF
chunk type. `jvmTest` also boots the ROMs, reading the screen by matching its RAM
against the OS font. It types `PRINT 6*7` and expects `42`, and draws MODE 2
colour bars, checking each colour. It also loads the first program from the
Introductory Cassette through the OS and compares RAM with the file on the tape,
and saves a program to a blank tape, then loads it back on a fresh machine
through a UEF image. Save state tests restore a Plus 1 + Plus 3 saved mid-way
through saving to disc, and a machine recording a tape, and check that each runs
on in step with the original, tick for tick, frame for frame.
The colour bars are also saved as a picture in `electron/build/test-frames/`. The
tests fail if the ROMs, tape or disc they use are missing.

For the expansions, the tests read and write sectors through the 1770 at both
densities, format a track, check the blank disc's free space map against ADFS's
checksum, and decode the Plus 1's registers and ROM pages. On the real ROMs, each
model boots and shows its banner, ADFS catalogues the Welcome disc, a program is
saved to a blank disc and loaded back, BASIC reads the joysticks and prints to
the printer port, and a cartridge's service ROM runs from either slot.

## Host module

`host` runs a machine for a front end, and uses no Swing or AWT, so another front
end can be built on it. It contains no emulation logic. What needs no Java is in
`host/src/commonMain/kotlin/elkslop/host`, the rest in
`host/src/jvmMain/kotlin/elkslop/host`, using only the JDK.

- `Emulator.kt`: runs the machine on its own thread, one frame at a time. Other
  threads send it commands through a queue and read finished frames. With sound,
  the blocking audio device paces the emulator, so the sound card's clock is the
  master clock (about 67 ms of buffer). Without sound, it sleeps to match
  emulated time to wall time. With Fast Loading on, it doesn't pace at all while
  the machine reads a tape. If the CPU executes a JAM opcode (which halts a
  real 6502) or the machine stops on an error, it pauses and tells its
  `Listener`, the front end.
- `AudioOutput.kt`: 48 kHz 16-bit mono. The ULA resamples its one-bit speaker
  output by averaging over each sample period (`UlaSound.startSampling`).
- `NaturalKeyboard.kt`: the Natural layout's modifier overrides and event queue.
- `CharacterKeys.kt`, `TextTyper.kt`: which keys type a character, and the typist
  behind paste-as-typing and the Keys menu (each key held for 2 frames, released for
  2, with a longer pause after RETURN; modifiers go down a frame before the last key).
- `DiscFile.kt`: reads and writes `.adf` and `.adl` disc images.
- `StateFile.kt`: reads and writes save states (gzipped `ElectronSnapshot`s),
  and knows where the state to resume from is kept: `~/Library/Application
  Support/Elkslop` on macOS, `%APPDATA%\Elkslop` on Windows and
  `$XDG_STATE_HOME/elkslop` (or `~/.local/state/elkslop`) elsewhere.
- `TapeFile.kt`: reads UEF images, gzipped or plain. `Cassette.kt` builds a
  BASIC or assembler source onto a tape with the `devkit`, for Insert Tape,
  `--tape` and `--run`, and knows what to type to run it.
- `MediaFiles.kt`: where to look for tapes and discs, and cartridge images.
- `Options.kt`, `Roms.kt`, `Headless.kt`: the command line, ROM loading, and the run
  without a window behind `--disassemble`.
- `EditorHost.kt`: debugs assembler sources from an editor, for `--debug-port`.

`host` tests type every mappable symbol into BASIC on the real ROMs and check
the result on screen. They also check that SHIFT + CAPS LK toggles caps lock
(and CAPS LK alone doesn't), that FUNC + 1 runs a `*KEY1` definition, that
CTRL stays held through a CTRL + BREAK reset, that the Natural layout keeps every
symbol however fast the keys roll over, that tape images load gzipped or
plain, that Fast Loading loads a whole program and hurries only while a tape
plays or records, that `--disassemble` and `--break` parse and run (stopping in
the OS's IRQ handler), that programs built from source load and run, that
`--model` and the disc, cartridge and printer options parse and work, that
`--boot` boots the Welcome disc, that a changed disc is saved to its file, and that
save states write and read back and which options start afresh.

## Desktop front end

`desktop/src/jvmMain/kotlin/elkslop/desktop` is the Swing window around `host`.

- `EmulatorWindow.kt`, `Main.kt`: menus and dialogs, start-up, and the host's own
  Swing look and feel. The Debug menu opens the `debugger` module's window on
  `Emulator.debugTarget`, with `ElectronLabels` (in `electron`) naming the OS entry
  points, vectors and ULA registers.
- `ScreenPanel.kt`: draws the 640 x 256 frame doubled vertically (5:4),
  letterboxed, with nearest-neighbour scaling.
- `KeyMapping.kt`: the host's keys to the Electron's, for both keyboard layouts.
- `AppIcon.kt`: the pixel-art acorn used as the window and Dock icon, drawn
  from a 32 x 32 grid in code. `IconExport.kt` writes it out for `jpackage`.

`desktop` tests check the key mappings.

## License

The emulator is licensed under the [BSD 3-Clause License](LICENSE). Third-party
files keep their own licenses. The ULA follows MAME's BSD-3-Clause Electron
driver, credited in [NOTICE](NOTICE). Source files carry SPDX headers, and
[REUSE.toml](REUSE.toml) covers files that can't. The ROM images in `roms/`, the
cassette images in `tapes/` and the disc image in `discs/` are © Acorn (and
Acornsoft) and included without a licence
(see [LICENSES/LicenseRef-Acorn-ROM.txt](LICENSES/LicenseRef-Acorn-ROM.txt)); the
ROM source reconstructions are not distributed.

## Acknowledgements

See [ACKNOWLEDGEMENTS.md](ACKNOWLEDGEMENTS.md) for the people and projects
the emulator relies on, including the Electron's own hidden ROM credits.

## ROM sources

Commented assembly for both ROMs is useful to read alongside the emulator:

- **OS 1.00:** [tom-seddon/electron_os_disassembly](https://github.com/tom-seddon/electron_os_disassembly),
  a disassembly that rebuilds the ROM byte for byte.
- **BBC BASIC II:** J.G. Harston's source reconstruction, `Basic2.zip` at
  [mdfs.net](https://mdfs.net/Software/BBCBasic/BBC/).

Neither has a licence, so they aren't in this repository. To download them into
`docs/rom-sources/` and check them against the SHA-256 of the versions we used, run:

```sh
docs/rom-sources/fetch.sh
```

[docs/rom-sources/README.md](docs/rom-sources/README.md) describes them and how
they relate to our ROMs.

## ROMs

`roms/os.rom` and `roms/basic.rom` are the Electron ROM images, each 16 KiB,
included in the repository so the emulator works straight after cloning. The
ROM tests use them, and the `host` build puts them in its jar, and so in the app. They
are not packaged into the `cpu:6502` or `electron` libraries. They are © Acorn and
not covered by the emulator's licence (see [License](#license)).

- `os.rom` is a direct dump of the OS 1.00 chip, from
  [tom-seddon/electron_os_disassembly](https://github.com/tom-seddon/electron_os_disassembly)
  (`orig/elk100.rom`, SHA-256 `efc902c0...8350`).
- `basic.rom` comes from the
  [Elkulator distribution](https://elkulator.acornelectron.co.uk/ElkulatorV1.0Win.zip).

`plus1.rom` (the Plus 1's 4 KiB Expansion ROM 1.00) and `adfs.rom` (ADFS 1.00,
16 KiB) come from Elkulator's Linux distribution. They are read only when a model
needs them, and `--roms DIR` looks for them in DIR too.

Elkulator's OS ROM also works, but was dumped through a running Electron and
has I/O register values in 48 places in `&FC00-&FEFF`, which garble the hidden
credits text. With the ULA read-back the emulator uses by default, it never shows
those addresses, so it behaves the same with either. See [docs/rom-sources/README.md](docs/rom-sources/README.md).

## Tapes

[`tapes/`](tapes/README.md) holds the Introductory Cassette that came with the
Electron, in English and German, and Acornsoft's Peeko-Computer, as UEF images
from [The Stairway to Hell](https://www.stairwaytohell.com/electron/other.html).
They are © Acorn and Acornsoft and not covered by the emulator's licence.
[tapes/README.md](tapes/README.md) lists what's on each one and where it came from.

To play one, choose **Tape > Insert Tape...** or start with a tape already in:

```sh
./run.sh --tape tapes/intro-english.uef --type 'CHAIN""\n'
```

Tapes load at the real 1200 baud, about 120 bytes a second, so the longer
programs take minutes. To skip the wait, turn on **Tape > Fast Loading**. It's
off each time you start the emulator. The whole machine then runs flat out while
it reads the tape (about 36x on the machine we tried), and the sound stops until
it returns to normal speed. Software still sees the real timing, so anything
that loads at normal speed should load the same way.

The title bar shows the tape's name, `[FAST]` when Fast Loading is on, and
`[MOTOR]` while the tape is moving. **Tape > Rewind** winds back to the start;
there is no fast forward.

To save a program, choose **Tape > New Blank Tape**, type `SAVE "NAME"`, and
press RETURN when the OS asks you to press RECORD. When the motor stops,
choose **Tape > Save Tape As...** to write the tape to a gzipped `.uef` file.
The recording lives in memory until then, and isn't saved automatically, so
save again after recording more. You can also record onto a tape you've
inserted: recording starts at the tape's position and overwrites what was
there, and the file it came from only changes when you save it. Fast Loading
speeds up recording too. With a Plus 3, type `*TAPE` first, or `SAVE` goes to
the disc.
Other `.uef` files work too, gzipped or plain, if they use the common chunks.
Tapes that rely on security cycles or other protection tricks may not load.
