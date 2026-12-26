# AppleIIslop

An Apple II, II Plus and IIe emulator written in Kotlin Multiplatform, with a
Swing desktop interface. The 6502 CPU and Apple II hardware run in
platform-independent modules, separate from the desktop display, audio and file
handling. Editors can debug assembler sources on it over the Debug Adapter
Protocol, and it carries on where it was when you quit.

![The Oregon Trail running in the AppleIIslop desktop emulator](docs/images/oregon-trail.png)

## Run

Requires JDK 17 or newer (`JAVA_HOME`, `.tools/jdk`, or Java on PATH).

```sh
./run.sh --no-disk                         # Applesoft BASIC
./run.sh --disk disks/dos33-master.dsk      # boot DOS 3.3
./run.sh --model IIe-enhanced --no-disk     # the enhanced IIe
./run.sh --no-disk --type 'PRINT 2+2\n' --screenshot build/basic.png
./run.sh --help
```

The Disk II interface is fitted by default. With no disk in drive 1 its boot ROM
waits for media: press **F12 / RESET** to enter BASIC, or use `--no-disk`.
Insert a disk and choose **Machine > Power Cycle** to boot it.

**Machine** provides pause, power cycle, **Restart As** another model,
[save states](#save-states) and sound. **Edit** pastes as typing.
**Keys** provides RESET, ESC, CTRL+C and the IIe's Caps Lock. **Tape** inserts WAV cassettes and
provides Play, Record, Stop, Rewind, Eject and Save As. **Disk** manages two drives with insert,
eject, blank disk, write protection and Save As. **View** offers 1x/2x scaling
and a green monitor. **Help > Keyboard** explains the controls; see also [Keyboard](#keyboard).
Menu shortcuts use Command on macOS and Ctrl+Shift elsewhere.

The window is 640 × 480 at 1x, with nearest-neighbour scaling and a 4:3 display.
Disk formats are `.dsk`/`.do` (DOS sector order), `.po` (ProDOS order) and `.nib`.
Desktop disk changes are saved to their source file when the motor stops,
on eject, or on shutdown. Disks inside a packaged app stay in memory until
**Save Disk As**. Headless runs never write back to source disk images. After queued typing ends,
they allow one second for the last command to execute, within the two-minute
extension limit; use `--frames` for programs needing longer execution.
A new blank disk needs formatting with DOS `INIT`; it has no filesystem yet.

Other options include `--model NAME`, `--disk2 FILE`, `--roms DIR`, `--frames N`,
`--mono`, `--no-sound`, `--state FILE`, `--debug-port N`, `--disassemble A-B`,
`--origin ADDR` and `--log-keys`. ROMs are included in the desktop jar; `--roms`
overrides them.

### Models

`--model` or **Machine > Restart As** picks the machine. The tape and disks stay
in when it restarts.

| Model | `--model` | CPU | Memory | ROMs |
|---|---|---|---|---|
| Apple II | `II` | 6502 | 48 KiB, 16 KiB Language Card | `apple2.rom`: Integer BASIC and the original monitor |
| Apple II Plus (default) | `II+` | 6502 | 48 KiB, 16 KiB Language Card | `apple2plus.rom`: Applesoft and the Autostart monitor |
| Apple IIe | `IIe` | 6502 | 64 KiB main, 64 KiB auxiliary | `apple2e.rom`, `video-iie.rom` |
| Enhanced Apple IIe | `IIe-enhanced` | 65C02 | 64 KiB main, 64 KiB auxiliary | `apple2e-enhanced.rom`, `video-iie-enhanced.rom` |

The II and II Plus share `video.rom`; every model with disks uses `disk2.rom` in
slot 6.

The original Apple II starts in its monitor at the `*` prompt and has no
Autostart, so it doesn't boot a disk by itself: `C600G` (or `6` CTRL+P) boots
drive 1, and CTRL+B starts Integer BASIC. `--run` types `C600G` first. DOS 3.3
then says `LANGUAGE NOT AVAILABLE`, as on a real II without a Language Card
holding Applesoft, so `.bas` programs can't run there; machine code can.

The IIe models have the auxiliary memory of an extended 80-column card. They
run 80-column text (`PR#3`), double lo-res and double hi-res, the alternate
character set with MouseText on the enhanced IIe, and the MMU's bank switches.
Open Apple and Solid Apple are push buttons 0 and 1, as on the real machine.

Not emulated: the IIc and IIGS, auxiliary memory beyond 64 KiB, and cards other
than the Disk II.

### Keyboard

RETURN is Enter, RESET is F12, and ESC is Escape. The left arrow and Backspace
erase, the right arrow copies, and CTRL+letter sends a control code.

The II and II Plus type capitals only. The IIe types lower case when
**Keys > Caps Lock** is off, and has Delete, Tab, and the up and down arrows.
Its Open Apple and Solid Apple keys are the left and right Option (Alt) keys.
Paste as Typing and `--type` follow Caps Lock too. The unenhanced IIe's
Applesoft takes keywords in capitals only, as the real one does.

### Save states

AppleIIslop saves the machine when you quit and carries on from there the next
time it starts: the model, memory, the screen, the tape and how far it has
wound, and the disks. The state is kept in `~/.appleiislop/resume.a2state`. A
disk inserted from a file stays in that file and is read from it again, so
changes made to it in the meantime aren't lost. **Machine > Delete Resume
State...** deletes that state; nothing is saved when you quit that time, so the
next start is fresh. Starting with a tape, disk, `--type`, `--run`,
`--screenshot` or `--disassemble` also starts fresh, as does `--model` with a
model other than the saved one, or `--no-disk` when the saved machine has the
Disk II; the state is then replaced on quitting.

**Machine > Save State As...** saves the machine to a file you name
(`.a2state`), and **Load State...** or `--state FILE` carries on from it. Named
states keep their own copies of the disks, so they still work however the disk
files change; a disk loaded from one has no file until **Save Disk As...**.

Save states hold everything except the ROMs: the CPU, main and auxiliary
memory, the Language Card and MMU switches, the video beam, the speaker, the
paddles, the tape and the Disk II with its disks' nibbles. They are tied to the
format's version (`Apple2Snapshot.VERSION`); one from another version isn't
loaded, and the machine starts fresh.

### Example: The Oregon Trail

With the game's disk images saved locally in `disks/`, boot the first disk:

```sh
./run.sh --disk disks/oregon-trail-1.dsk
```

When the game asks for the other side, choose **Disk > Drive 1 > Insert Disk...**
and select `oregon-trail-2.dsk`. These game images are not bundled with the project.

## Cross-development

Build and run Applesoft BASIC (`.bas`) or 6502 assembly (`.asm`) source, or
machine code from another assembler or compiler (`.bin`, named with its load
address in hex):

```sh
./run.sh --run programs/hello.bas
./run.sh --run programs/colors.asm
./run.sh --run programs/hcolors.asm
./run.sh --run programs/greeting.asm
./run.sh --run programs/mandelbrot.asm
./run.sh --run build/hello.bin@6000          # BLOAD at $6000 and CALL it
./gradlew :devkit:buildPrograms
./gradlew :devkit:run --args="--symbols -o build/greeting.dsk programs/greeting.asm"
```

`--disk`, `--disk2` and **Disk > Insert Disk** also accept sources. They are built
onto a fresh bootable DOS 3.3 disk; source files are never overwritten by disk
writes. Use **Save Disk As** to keep changes. `--run` boots drive 1 and types
the appropriate DOS load/run commands before any `--type` text. Disk images
passed to `--run` simply boot, like `--disk`. These options require Disk II.
A `.bin` runs from its load address, or from the devkit's `--exec` address.

The CLI matches the sibling devkits (`-o`, `--name`, `--exec`, `--symbols`,
`--all`). Assembly uses the C64 devkit syntax; BASIC is Applesoft, not BBC BASIC
or Commodore BASIC. See [programs/README.md](programs/README.md) for syntax,
loading commands and limits.

## Debugger

Open **Debug > Debugger...** (Command+B on macOS, Ctrl+Shift+B elsewhere),
or choose **Break into Debugger** to pause first. The window shows registers,
flags, stack, disassembly, memory and breakpoints. Memory inspection respects
the current Language Card bank without triggering hardware I/O.

In the debugger, **F5** continues, **F6** pauses, **F7** steps into,
**F8** steps over a subroutine, and **Shift+F8** steps out. **F9** toggles a
breakpoint on the selected instruction; clicking its left edge or double-clicking
the line does the same. Right-click an instruction to run to it.
Closing the debugger leaves its breakpoints active.

Use `--break ADDR` to set a hex breakpoint at startup; repeat it for more.
With `--disassemble` or `--screenshot`, the headless run stops at the first
breakpoint reached and reports the registers:

```sh
./run.sh --no-disk --break FDED
./run.sh --no-disk --break FDED --disassemble FDED-FDF6
```

Breakpoints stop before the instruction executes. If none is reached, the
headless run ends at its usual frame limit, including any media/typing extension.

### Debugging in IntelliJ and other editors

With `--debug-port`, an editor that speaks the
[Debug Adapter Protocol](https://microsoft.github.io/debug-adapter-protocol/)
can debug an `.asm` source on the Apple II: breakpoints in the source, stepping
by line, and the registers, labels and constants when it stops.

To set up IntelliJ, once:

1. Install the LSP4IJ plugin (0.31 or later).
2. In Settings | Build, Execution, Deployment | Debugger | Debug Adapter
   Protocol, add a debug adapter named `AppleIIslop`. On its Server tab:
   - Command: `./run.sh --debug-port 0` (0 picks any free port);
     add `--model IIe-enhanced` or another model to debug on that
   - Log pattern before proceeding:
     `DAP server listening at: ${address}:${port}`
3. On its Mappings tab, add the file name pattern `*.asm`, with language id
   `6502`. Without it, IntelliJ doesn't allow breakpoints in the source.
4. Add a run configuration of the type Debug Adapter Protocol that uses the
   `AppleIIslop` adapter. On its Configuration tab:
   - Working directory: the root of this project
   - File: the source to debug, such as `programs/greeting.asm`
   - Debug Mode: Launch
   - DAP parameters: `{"type": "appleiislop", "request": "launch", "program": "${file}"}`

Then click in the gutter of the source to set a breakpoint, and debug that
configuration. It starts AppleIIslop, builds the source onto a DOS 3.3 disk in
drive 1, power cycles, and loads and runs it, as `--run` does. IntelliJ's
Console shows AppleIIslop's own messages; what the program prints is on the
Apple II's screen.

Other editors can start `./run.sh --debug-port 4711`, wait for the
`DAP server listening` line, connect to that port and send a `launch`
request with the source as `program`, and `"stopOnEntry": true` to stop at its
first instruction.

A step runs the whole source line. Calls to code without source, such as the
monitor's COUT, are stepped over, and interrupts run unseen. The 6502 keeps no
record of calls, so the call stack is a guess from the return addresses on the
stack. Evaluate takes a register, a label, a constant or an address such as
`$6010`. Breakpoints are addresses, so they also stop other code that runs
there. BASIC programs can't be debugged this way, and registers and memory
can't be changed. Debugging needs the Disk II, so not with `--no-disk`.

## Cassettes

Use `./run.sh --no-disk` for Applesoft's cassette commands. Tape playback and
recording run at real speed, using the original ROM routines and the emulated
cassette input/output jacks. The recorder has manual controls: the Apple II
cannot start or stop its motor. Tape audio is not mixed into the host speaker.

To load:

1. **Tape > Insert Tape...** selects a WAV file.
2. Type `LOAD` and press Return, then select **Tape > Play**.
3. When the BASIC prompt returns, type `RUN`.

To save:

1. Enter a BASIC program, then choose **Tape > New Blank Tape** and **Record**.
2. Type `SAVE` and press Return (without a filename).
3. Wait for the BASIC prompt, choose **Stop**, then **Save Tape As...**.

**Rewind** stops and returns to the start; choose **Play** to replay. Recording
writes over the tape at its current position and extends it as needed. Save As
stops the recorder and exports a snapshot. Recordings stay in memory until
saved: save before ejecting, replacing a tape or closing the application.
Power Cycle keeps the tape, stopped and rewound; RESET leaves the recorder alone.

The CLI inserts and starts playback automatically:

```sh
./run.sh --no-disk --tape program.wav --type 'LOAD\nRUN\n'
./run.sh --no-disk --tape program.wav --type 'LOAD\nRUN\n' --screenshot build/tape.png
```

Headless runs wait for playback to finish, up to the usual two-minute extension
beyond `--frames`; increase `--frames` for longer tapes. For short-leader tapes,
use the window's manual Play control after typing LOAD.

Supported input: uncompressed PCM WAV, 8- or 16-bit, mono or stereo, 8–192 kHz.
Stereo channels are averaged; opposite-phase channels can cancel, so convert
such recordings to one channel first. Output is mono 16-bit WAV (44.1 kHz for
new tapes). Compressed audio, UEF and CAS images are not supported. Clean ROM
recordings are tested; noisy archival recordings may need audio cleanup.

Cassette regression tests save a BASIC program through the real ROM, export
WAV, then load and run it in a fresh machine through the headless CLI path.
The input comparator polarity was checked against
[MAME's Apple II driver](https://github.com/mamedev/mame/blob/master/src/mame/apple/apple2.cpp).

## Structure

- `cpu/src/commonMain`: the NMOS 6502 with its undocumented opcodes, and the
  65C02 of the enhanced IIe; disassembler, breakpoints and stepping, and the
  `StateWriter`/`StateReader` that save states are written with. It is
  Beebslop's CPU module with the package renamed.
- `apple2/src/commonMain`: the machines. `Apple2Model` lists the models and
  their ROMs; `Apple2Machine` wires RAM, the Language Card, the IIe's MMU and
  auxiliary memory (`IieMmu`), the memory bus, keyboard latch, soft switches,
  speaker, game I/O, cassette, video and slot-6 Disk II. `Apple2Snapshot` is a
  save state; `Apple2Labels` names the monitor's routines and the soft switches
  for debuggers.
- `debugger/src/jvmMain`: the debugger session, shared by every front end, and
  the reusable Swing debugger window.
- `dap/src/jvmMain`: a Debug Adapter Protocol server for any machine with a
  `DebugTarget`, ported from Beebslop. `DapServer` listens on 127.0.0.1 for one
  editor at a time and refuses anything but the protocol's own headers, so a
  web page can't send it requests; `DapSession` answers the editor; `DapHost`
  is what the emulator provides; `Json` is a small JSON reader and writer.
- `devkit`: host assembler, Applesoft tokenizer, DOS disk writer and build CLI.
  An `Assembly` keeps each instruction's source line, for debuggers.
- `host`: runs a machine for a front end, and uses no Swing or AWT, so another
  front end can be built on it. `Emulator` runs the machine on its own thread,
  paced by the audio device or the clock, takes commands through a queue,
  saves disks back to their files, and takes and restores save states.
  `AudioOutput` and `SoundFade` play the speaker, faded in and out on pause.
  `DiskFile`, `TapeFile`, `Floppy` and `StateFile` read and write disk images,
  WAV tapes, disks built from source, and save states. `Options`, `Roms` and
  `Headless` are the command line, ROM loading, and the run behind
  `--screenshot` and `--disassemble`. `EditorHost` debugs assembler sources
  from an editor, for `--debug-port`.
- `desktop/src/jvmMain`: the Swing window around `host`: menus and dialogs,
  key mapping, the screen panel, PNG screenshots and the icon.

Core modules declare JVM, macOS, Linux and Windows Native targets. Verification
so far covers JVM only. Video supports 40- and 80-column text, lo-res, hi-res,
double lo-res and double hi-res, mixed mode, page switching and approximate
NTSC artifact colours. Cassette I/O uses PCM WAV recordings; paddles exist in
the core but have no host input mapping. Copy-protected disk timing and analog
composite-video effects are not complete.

## Build and verify

```sh
./gradlew :cpu:jvmTest :apple2:jvmTest :debugger:jvmTest :dap:jvmTest :devkit:jvmTest :host:jvmTest :desktop:jvmTest :desktop:fatJar
java -jar desktop/build/libs/appleiislop.jar --no-disk
./gradlew :desktop:packageApp
./gradlew :desktop:packageDmg       # macOS only
```

Gradle is pinned to 9.7.0 and Kotlin to 2.4.21.
Native packages include a Java runtime. JVM tests and the runnable jar have
been verified with Gradle; native package tasks have not been exercised.

Tests cover BASIC execution and RESET, DOS boot/save/reload, sector-order and
nibble round trips, bundled ROMs, screenshot output, debugger stepping and option
validation. Cross-development tests compare tokens against the Applesoft ROM
and boot/load/run source-built disks and `.bin` files through Disk II.

The CPU runs Klaus Dormann's functional tests for the 6502 and, as the enhanced
IIe's 65C02, his extended opcodes test and Bruce Clark's decimal mode test.
Every model starts its own BASIC or monitor from the real ROMs; the IIe's MMU
switches between main and auxiliary memory, 80 columns show the auxiliary
character first, and double hi-res takes its colours from groups of four dots.
Save states of every model carry on exactly where they were, disks keep their
nibbles, and a state fits only its own kind of machine. In `host`, an editor
debugs `greeting.asm` over a socket on the II Plus and the enhanced IIe, the
resume state reads its disk from the file, and a failing command pauses the
machine.

## Credits and licensing

Source code is BSD-3-Clause; see [LICENSE](LICENSE) and [NOTICE](NOTICE).

See [ACKNOWLEDGEMENTS.md](ACKNOWLEDGEMENTS.md) for the people whose hardware,
documentation, emulator research and CPU tests this project relies on.

ROM and operating-system disk images are separate third-party material, not
covered by the source-code licence; see `roms/README.md` and `disks/README.md`.
