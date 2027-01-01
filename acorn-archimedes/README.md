# Acorn Archimedes emulator

An emulator of the Acorn Archimedes machines with an ARM2 (the A305, A310,
A3000 and the A400 series, the first ARM machines), an ARM3 (the A540 of 1990 and
the A5000 of 1991) or an ARM250 (the A3010, A3020 and A4000 of 1992) in Kotlin
Multiplatform. It is built
the same way as its siblings, the [Acorn Electron](../acorn-electron/README.md)
and [BBC Micro](../bbc-micro/README.md) emulators: a platform-free emulation
core, a host layer that runs it without
any UI, a Swing desktop front end, and headless tests that run the real ROM.

It runs RISC OS 3.11 to the desktop, reads and writes ADFS floppy discs and
hard discs (ST506 on the A400 series, IDE on the A5000s, A3020 and A4000), and plays
sound. It saves the machine to carry
on from later, and editors can debug ARM assembler on it over the Debug Adapter
Protocol. By default it is an
A440/1: 4MB of RAM and a 20MB hard disc.

## Run it

```sh
./run.sh                               # open the emulator window
./run.sh --scale 2                     # a 1664 x 1152 window
./run.sh --disc mydisc.adf             # with a disc in drive 0
./run.sh --model A310                  # a 1MB A310, with no hard disc
./run.sh --model A4000                 # an ARM250 machine, with an IDE hard disc
./run.sh --model A5000-Alpha           # the fastest: an ARM3 at 33 MHz
./run.sh --model A540 --ram 16M        # the most RAM
./run.sh --model A5000 --fpa --run programs/mandelfp.asm   # with a floating point chip
./run.sh --run programs/circles.bas    # build a BASIC source onto a disc and run it
./run.sh --run programs/hello.asm      # the same for ARM assembler
./run.sh --screenshot desktop.png      # no window: boot, save a PNG, exit
./run.sh --disassemble 3800000-3800040 # no window: boot, then list ARM code
./run.sh --run programs/hello.asm --break loop   # stop at a label, in the debugger
./run.sh --help
```

`run.sh` builds `desktop/build/libs/acorn-archimedes.jar` with Gradle if needed, then
runs it. It needs a JDK 17 or newer: `$JAVA_HOME`, else `.tools/jdk`, else
`java` on the `PATH`. The ROM is built into the jar.

| Option | Meaning |
|---|---|
| `--roms DIR` | Directory with `riscos311.rom` (default: built in) |
| `--model NAME` | `A305`, `A310`, `A3000`, `A410/1`, `A420/1`, `A440`, `A440/1`, `A540`, `A5000`, `A5000-Alpha`, `A3010`, `A3020` or `A4000` (default: `A440/1`) |
| `--ram SIZE` | `512K`, `1M`, `2M` or `4M`, in place of the model's own. The A5000s also take `8M`; the A540 takes `4M`, `8M`, `12M` or `16M` |
| `--fpa` | With an FPA10 floating point chip, for the `A540` and `A5000` (see [The FPA10](#the-fpa10)) |
| `--hd FILE` | The hard disc image for drive :4, of the kind the model takes (default: `~/.arcslop/harddisc4.hdf`, or `idedisc4.hdf` there for the A5000s, A3020 and A4000, made blank if missing). Without a window, a blank disc unless this is given |
| `--cmos FILE` | Where the CMOS RAM is kept (default: `~/.arcslop/cmos.bin`); a missing file starts with RISC OS's defaults |
| `--state FILE` | Carry on from a save state made with Machine > Save State As (see [Save states](#save-states)) |
| `--scale N` | Window size: 1, 1.5 or 2; 1 is 832 x 576 |
| `--disc FILE` | Put an ADFS disc image (`.adf`, `.adl`) in drive 0; a BASIC (`.bas`) or assembler (`.asm`) source, or machine code given with its load address (`code.bin@8000`), is built onto a disc first |
| `--disc1 FILE` | Put an ADFS disc image or source in drive 1 |
| `--run FILE` | Build a source onto a disc in drive 0, then at the desktop open the command line and run it |
| `--type TEXT` | At the desktop, open the command line (F12) and type TEXT; `\n` starts a new line |
| `--screenshot FILE` | Run without a window, save a PNG of the picture, then exit |
| `--seconds N` | Seconds to run before the screenshot or listing (default: 25; longer if `--run` or `--type` is still typing, and with `--break` at least 10 more after it) |
| `--disassemble A-B` | Run without a window, then list the code from hex address A to B |
| `--break ADDR` | Stop at ADDR and open the debugger; repeat for more. ADDR is hex, or a label in the `--run` program. With `--run` or `--type` it is set once the command line opens. Without a window (with `--disassemble` or `--screenshot`), the run ends there and the registers are printed |
| `--debug-port N` | Let an editor debug `.asm` sources over the Debug Adapter Protocol on port N of this computer; 0 picks a free one (see [Debugging in IntelliJ and other editors](#debugging-in-intellij-and-other-editors)) |
| `--no-sound` | Run without sound |

Over the picture, the Archimedes pointer is where your pointer is: the left
button is SELECT, the right MENU and the middle ADJUST. For games that read the
mouse's movement instead, Machine > Capture Mouse, Cmd+M (Ctrl+Shift+M off
macOS), hands the mouse over until you press it again. Keys are mapped by position on a UK layout; End is COPY, Pause
is BREAK and Option/Alt is ALT. F12 at the desktop opens a command line.

**Machine** has Pause, Reset, Power Cycle, Restart As (switch to another model, keeping the CMOS RAM, floppies and hard disc), Save State As, Load State, Delete Resume State, Capture Mouse and Sound; **Edit**
has Paste as Typing; **Disc** has Run Program (Cmd+R), which builds a source
and runs it as `--run` does, and inserts, makes, ejects, write-protects and
saves the discs in drives 0 and 1 (a disc loaded from a writable file is saved
back when the drive motor stops; Insert Disc also takes a source or a `.bin`); **Debug**
opens the debugger; **Keys** has keys a host keyboard lacks; **View** sets the
size.

The first run has no CMOS RAM file, so the emulator starts with RISC OS's default
configuration. Holding DELETE at power-on makes RISC OS write it again.

### Models

| Model | CPU | RAM | Hard disc |
|---|---|---|---|
| A305 | ARM2 | 512K | |
| A310, A3000 | ARM2 | 1MB | |
| A410/1 | ARM2 | 1MB | ST506 controller only (`--hd` adds a drive) |
| A420/1 | ARM2 | 2MB | ST506, 20MB |
| A440, A440/1 | ARM2 | 4MB | ST506, 20MB |
| A540 | ARM3, 26 MHz | 4MB | |
| A5000 | ARM3, 25 MHz | 2MB | IDE, 40MB |
| A5000 Alpha | ARM3, 33 MHz | 4MB | IDE, 40MB |
| A3010 | ARM250 | 1MB | |
| A3020, A4000 | ARM250 | 2MB | IDE, 40MB |

The chips are the same in all the ARM2 models; the A3000 is an A310 in a keyboard
case. Every model has the MEMC1a, which RISC OS 3 needs; the first A305s, A310s
and A440s had the MEMC1. The A440's hard disc interface is modelled as the
A440/1's.

The ARM250 has the CPU, MEMC, IOC and VIDC on one chip, and runs at 12 MHz
where the ARM2 runs at 8. The ARM3 runs at 25 to 33 MHz, as long as its 4K cache
has what it needs: memory runs at 12. RISC OS turns the cache on; `*Cache Off`
makes the A5000 about as fast as an ARM250 machine.

The A540 is built like the ARM2 models, with a faster CPU, a choice of video
clocks for VGA monitors, and a MEMC for every 4MB of RAM, up to 16MB. Its hard
disc was a SCSI one on an expansion card, with its driver in the card's own ROM.
Expansion cards aren't emulated, so here it has floppies only.

The A5000s and the ARM250 machines have an IOEB, and an 82C711 for the discs, so they
also take 1.6MB high density floppies (F format); on the other models such a disc
can't be read. (The first A5000s had an 82C710.) The A4000 is an A3020 in
another case. Not emulated: joysticks (the A3010's ports have nothing plugged in), the
82C711's serial and printer ports, and the chip with the machine's unique
number.

The hard disc is drive :4 (`HardDisc4` on the icon bar). Its image is the
disc's sectors in order, 32 to a track and 4 heads: 256-byte ones for ST506, so
a 20MB disc (615 cylinders) is 20,152,320 bytes, and 512-byte ones for IDE, so
a 40MB disc (640 cylinders) is 41,943,040. An image formatted with
other numbers of heads and sectors says so in its boot block, and is used that way.
The two kinds can't be exchanged, so each has its own file. The image is saved back a couple of seconds
after RISC OS last writes to it, and when the emulator quits. A missing image is
made blank, formatted as RISC OS 2 formatted hard discs (old map, new
directories), which RISC OS 3.11 uses as it is. On a model with a hard disc,
RISC OS is configured for one (`*Configure HardDiscs 1`, or `IDEDiscs 1`) if the CMOS RAM
doesn't say so already.

### The FPA10

The ARM has floating point instructions, such as `ADFD F0,F1,F2`, but no
Archimedes ARM does them itself. They trap, and RISC OS's FPEmulator module does them
in software, on every model. The A540 and A5000 have a socket for an FPA10, a
chip that does the common ones; `--fpa` puts one in. It was made for 26 MHz, so
the A5000 Alpha doesn't take it.

It only makes a difference to programs that use these instructions: BASIC64, and many
compiled ones, but not BASIC V, which has floating point routines of its own.

| On an A5000 | FPEmulator | FPA10 |
|---|---|---|
| `programs/mandelfp.asm` | 49 s | 8 s |
| 50,000 rounds of `A=A+B*C-B` in BASIC64 | 7.6 s | 1.1 s |

BASIC V does that last one in 1.4 seconds without the chip. An interpreter spends
most of its time on reading the program, so in BASIC the chip gains little over
BASIC V's own routines; in machine code it gains a lot.

The chip leaves square roots, sines and the like, and infinities, NaNs and
results out of range, to FPEmulator, which must be version 4 or later. RISC OS
3.11 has 2.87 in its ROM, which doesn't know the chip: programs that only add,
subtract, multiply, divide, compare and convert still work with it, but `SQTD`
gives 0. Acorn's upgrade kit came with a newer one on a disc. RISC OS Open has
4.39 for RISC OS 3.1, in the System resources on its
[downloads page](https://www.riscosopen.org/content/downloads/common), with a BASIC64
that needs it. To put both on a disc:

```sh
mkdir -p build/fpe && cd build/fpe
curl -O https://www.riscosopen.org/zipfiles/platform/common/PlingSystem.zip
unzip -p PlingSystem.zip '!System/310/Modules/FPEmulator' > FPEmulator,ffa
unzip -p PlingSystem.zip '!System/310/Modules/BASIC64' > BASIC64,ffa
cd ../..
../gradlew :devkit:run --args="build/fpe/FPEmulator,ffa build/fpe/BASIC64,ffa --title FPE -o discs/fpe.adl"
./run.sh --model A5000 --fpa --disc discs/fpe.adl --type "RMLoad FPEmulator\n"
```

A module loaded this way is gone after a reset, but a saved state keeps it. An
installed FPA10 stays with the machine in save states; choosing a model from the
menu starts one without.

### Debugger

**Debug > Debugger...** (Cmd+B on macOS, Ctrl+Shift+B elsewhere) opens a
window on the running machine. It shows:

- the code around the PC, with SWI names (`SWI OS_WriteC`) and labels;
- R0-R14, the PC and the flags of the current mode;
- R13 and R14 of every mode, and FIQ's own R8-R12;
- F0-F7 and the floating point status, on a machine with an FPA10;
- the stack upwards from R13, the breakpoints, and a memory dump.

While the machine runs they update ten times a second, from a copy of memory
made on the emulation thread. When it stops, the code follows the PC.

| Key | Action |
|---|---|
| F5 | Continue |
| F6 | Pause |
| F7 | Step into: one instruction, or into an exception handler |
| F8 | Step over: a `BL`, a `SWI`, or a call made by `MOV R14,PC` and a jump, runs whole; interrupts on the way run to their return |
| Shift+F8 | Step out: run until the routine or handler returns |
| F9 | Toggle the breakpoint on the selected line |

These keys work in the debugger window; in the main window they are still the
Archimedes' function keys. On macOS, hold Fn for them if they control the Mac.

Click a line's left edge, or double-click it, to toggle its breakpoint. Right-click
for Run to Here, and to show the code or memory a branch or load points at. **Go
to** and the memory address take hex, a label, or a register (`R13`, `PC`).
Closing the window stops the updates; breakpoints stay set. **Debug > Break into
Debugger** pauses the machine and opens the window.

The ARM has no call or return instructions, so stepping goes by the idioms:
a return writes the PC from R14 (`MOV PC,R14`, `MOVS PC,R14`,
`SUBS PC,R14,#4`), loads it with `LDM`, or pops it with `LDR PC,[R13],#4`.
Code that returns some other way, such as through a jump table, can make step
out run on to the next breakpoint.

Wimp tasks all run at &8000, swapped in turn, so a breakpoint in application
space can stop in whichever task is there. `--break` with `--run` waits until
the command line is open, when only the program will run there.

### Debugging in IntelliJ and other editors

With `--debug-port`, an editor that speaks the
[Debug Adapter Protocol](https://microsoft.github.io/debug-adapter-protocol/)
can debug an `.asm` source on the Archimedes: breakpoints in the source,
stepping by line, and the registers, flags, labels and constants when it stops.

To set up IntelliJ, once:

1. Install the LSP4IJ plugin (0.31 or later).
2. In Settings | Build, Execution, Deployment | Debugger | Debug Adapter
   Protocol, add a debug adapter named `Archimedes`. On its Server tab:
   - Command: `./run.sh --debug-port 0` (0 picks any free port);
     add `--model A310` or another model to debug on that
   - Log pattern before proceeding:
     `DAP server listening at: ${address}:${port}`
3. On its Mappings tab, add the file name pattern `*.asm`, with language id
   `arm`. Without it, IntelliJ doesn't allow breakpoints in the source.
4. Add a run configuration of the type Debug Adapter Protocol that uses the
   `Archimedes` adapter. On its Configuration tab:
   - Working directory: the root of this project
   - File: the source to debug, such as `programs/hello.asm`
   - Debug Mode: Launch
   - DAP parameters: `{"type": "acorn-archimedes", "request": "launch", "program": "${file}"}`

Then click in the gutter of the source to set a breakpoint, and debug that
configuration. It starts the emulator, builds the source onto a disc in drive 0,
powers the machine on and, once the desktop is up (about 22 seconds), runs the
program from the F12 command line. The breakpoints are set only then, as other
Wimp tasks run at &8000 before it. IntelliJ's Console shows the emulator's own
messages; what the program prints is on the Archimedes' screen.

Other editors can start `./run.sh --debug-port 4711`, wait for the
`DAP server listening` line, connect to that port and send a `launch`
request with the source as `program`, and `"stopOnEntry": true` to stop at its
first instruction.

There is no VS Code support yet. VS Code speaks the protocol, but it only
debugs with debugger types that an installed extension provides, and has no
built-in way to set up another server by hand, as LSP4IJ has. The emulator would need
a small extension that names the debugger, starts or connects to it, and allows
breakpoints in `.asm` files. It would be kept outside this repository, which
has no editor-specific files.

A step runs the whole source line. Step into follows a `BL` whose condition
passes; calls to code without source, such as SWIs and the ROM, are stepped
over, and interrupts run unseen. The ARM keeps no record of calls, so the call
stack is a guess: R14, then the words on the stack at R13 that point just after
a `BL`. Evaluate takes a register, a label, a constant or an address such as
`&8010`. Breakpoints are addresses, so they also stop other code that runs
there. BASIC programs can't be debugged this way, and registers and memory
can't be changed.

## Programs

Write BBC BASIC V (`.bas`) or ARM assembler (`.asm`) on the host, and run it
with `--run` or **Disc > Run Program**. The devkit builds it onto an ADFS disc
in drive 0; once the desktop is up, the emulator presses F12 and types
`Run ADFS::0.$.NAME`. BASIC runs in BASIC V; assembled code that starts at
&8000 is an Absolute file, run as an application, and should end with
`SWI "OS_Exit"`. Mistakes are reported with the file and line, as in
`programs/hello.asm:7: No such label or constant: lop`.

Machine code from another assembler or compiler goes on the disc as it is,
named with its load address: `--run code.bin@8000` loads the file `code.bin`
at &8000 and runs it there, as an Absolute file. At any other address it keeps
that address as its load and execution address.

To make disc images to keep, or to use on another emulator or a real machine:

```sh
../gradlew :devkit:buildPrograms   # every source in programs/ -> programs/build/programs.adl
../gradlew :devkit:run --args="programs/hello.asm -o hello.adl"
../gradlew :devkit:run --args="--list hello.adl"
```

[`programs/README.md`](programs/README.md) describes the BASIC and assembler
syntax and the devkit's own options.

## Discs

`discs/hello.adl` is a disc made by the devkit, with `programs/helloworld.bas`
on it as `Hello`. Run `./run.sh --disc discs/hello.adl` and then, at the F12
command line, `Run ADFS::0.Hello`, or double-click it in the filer. Rebuild it
with `../gradlew :devkit:run --args="programs/helloworld.bas --name Hello --title Hello -o discs/hello.adl"`.

## Save states

The emulator saves the machine when you quit and carries on from there the next time
it starts: the model and its RAM, the desktop and the programs running on it,
the screen mode, and the discs. The state is kept in
`~/.arcslop/resume.arcstate`, beside the CMOS RAM and the hard disc. A floppy
inserted from a file, and the hard disc, stay in their files and are read from
them again, so changes made to them in the meantime aren't lost.
**Machine > Delete Resume State...** deletes that state; nothing is saved when
you quit that time, so the next start is fresh. Starting with a disc, `--type`
or `--run` also starts fresh, as does `--model`, `--ram` or `--fpa` other than the
saved machine's, or `--hd` with another hard disc than the one it was saved with; the
state is then replaced on quitting.

**Machine > Save State As...** saves the machine to a file you name
(`.arcstate`), and **Load State...** or `--state FILE` carries on from it. Named
states keep their own copies of the discs, so they still work however the disc
files change; a floppy loaded from one has no file until **Save Disc As...**.
A named state also keeps the hard disc: RISC OS keeps the disc's free space map
in RAM, so the machine can only carry on with the disc as it was. Loading one
asks first, then replaces the hard disc in `~/.arcslop/harddisc4.hdf` (or
`idedisc4.hdf`, or the `--hd` file) with the state's copy.

Save states hold everything except the ROM, including the CMOS RAM, which then
replaces the one in `~/.arcslop/cmos.bin`. A state saved while a floppy command
is running is taken just after it ends; one that doesn't end within 2 seconds,
waiting on an empty drive, is saved as though it failed, and ADFS tries it
again. States are tied to the format's version (`ArcSnapshot.VERSION`); one
from another version isn't loaded, and the machine starts fresh.

### The Apps discs

RISC OS 3.11 machines came with two Applications discs: Draw's and Paint's
examples, !Alarm, !Calc, !Chars, !Help, !Maestro, games such as !Patience,
the printer drivers, fonts and more. RISCOS Ltd (now 3QD Developments) offers
them as zips in <https://www.riscos.com/ftp_space/310/index.htm>, for
personal use on an emulator only: they may not be passed on, so `discs/` is
ignored by git and the images have to be built on each machine.

```sh
mkdir -p build/riscos-apps && cd build/riscos-apps
curl -O https://www.riscos.com/ftp_space/310/files/app1.zip \
     -O https://www.riscos.com/ftp_space/310/files/app2.zip
cd ../..
../gradlew :devkit:run --args="--zip build/riscos-apps/app1.zip --format E --title Apps1 -o discs/apps1.adf"
../gradlew :devkit:run --args="--zip build/riscos-apps/app2.zip --format E --title Apps2 -o discs/apps2.adf"
../gradlew :desktop:run --args="--disc discs/apps1.adf"
```

Apps 1 needs the 800K E format. Open the drive from the icon bar and
double-click an application. At the F12 command line, start one with
`*WimpTask Run ADFS::0.!Patience` (a plain `Run` says the Wimp is active).

## What is emulated

| Part | File | Notes |
|---|---|---|
| ARM2 | `../common/cpu/arm/.../Arm2.kt` | 26-bit, all four modes and banked registers, MUL/MLA, aborts; S/N/I cycle timing at 8 MHz. No SWP or coprocessors, as on the ARM2 |
| ARM250 | `../common/cpu/arm/.../Arm250.kt` | The ARM2 with SWP and SWPB, at 12 MHz; its MEMC, IOC and VIDC are those below |
| ARM3 | `../common/cpu/arm/.../Arm3.kt`, `.../Arm3Cache.kt` | The ARM2 with SWP, SWPB and coprocessor 15, at 25, 26 or 33 MHz, with a 4K cache. The cache counts for time only, so a program that forgets to flush it still works |
| FPA10 | `../common/cpu/arm/.../Fpa10.kt` | Load, store, arithmetic, compares and conversions, exactly rounded, in every precision and rounding mode; traps, late or synchronous, for what the chip leaves to FPEmulator. The ARM goes on while it works, with the data sheet's times. Products are exact where the real chip's could be 1 or 2 out in the last place |
| Disassembler | `../common/cpu/arm/.../Disassembler.kt` | Acorn syntax |
| Debugger | `../common/cpu/arm/.../Debugger.kt`, `../common/debugger/` | Breakpoints and stepping for any of the machines; the Swing window |
| MEMC1a | `archimedes/.../Memc.kt` | Page table (CAM) and protection levels, 512K-4M RAM, or up to 16M with several MEMCs, ROM at 0 after reset, video, cursor and sound DMA |
| IOC | `archimedes/.../Ioc.kt` | Timers, IRQ/FIQ, the keyboard serial link, I2C, the peripheral banks; no podules |
| VIDC1a | `archimedes/.../Vidc.kt` | Line-based picture, 1-8 bpp, cursor, logarithmic stereo sound |
| Keyboard | `archimedes/.../Keyboard.kt` | The keyboard's own processor, at the protocol level: keys, mouse, LEDs |
| PCF8583 | `archimedes/.../Pcf8583.kt` | CMOS RAM and the real-time clock, on I2C |
| WD1772 | `archimedes/.../Wd1772.kt` | The ARM2 models' floppy controller, with ADFS D/E (800K), L (640K), M and S images |
| HD63463 | `archimedes/.../Hd63463.kt` | The A4x0/1's ST506 hard disc controller, at `&32D0000`, as RISC OS's ADFS drives it; commands finish at once |
| Latches | `archimedes/.../ArcMachine.kt` | The ARM2 models' and the A540's drive select and disc control; on the A540 also latch C, at `&3350048`: VIDC's clock |
| IOEB | `archimedes/.../Ioeb.kt` | The A5000s' and ARM250 models' extra I/O chip: VIDC's clock, the monitor type and the A3010's joystick ports |
| 82C711 | `archimedes/.../SuperIo.kt`, `.../Fdc765.kt` | The A5000s' and ARM250 models' Super I/O chip, at `&3010000`: its configuration, and its floppy controller, with the same images as the WD1772 and F (1.6MB). Its serial and printer ports read as idle |
| IDE | `archimedes/.../Ide.kt` | The A5000s', A3020's and A4000's hard disc, through the 82C711; commands finish at once |
| Save states | `archimedes/.../ArcSnapshot.kt`, `../common/cpu/core/.../StateData.kt` | Every chip's state, the CPU's and the discs', in a versioned binary format |

The machine runs about eight times faster than real time (25 seconds in about 3) when
nothing holds it back; the ARM3 models about four times.

## Build and test

```sh
../gradlew jvmTest
../gradlew :desktop:fatJar     # build acorn-archimedes.jar
../gradlew :desktop:packageDmg # macOS installer: desktop/build/jpackage/dmg/Acorn Archimedes-1.0.0.dmg
../gradlew :desktop:packageApp # just the app (Acorn Archimedes.app on macOS), on any OS
```

The packages, built by jpackage from the JDK that runs Gradle, carry their own
Java runtime and `discs/hello.adl`; the Apps discs stay out, as they may not
be passed on. They aren't signed, so macOS asks before opening the app the
first time (Control-click it and choose Open).

The ROM tests boot RISC OS headless: to the desktop, with DELETE held to reset
the CMOS RAM, and with 8 to 16MB of RAM; with a blank disc that is formatted
(`*Format 0 L`, and `F` on an A3010 and A5000) and saved to; and as an A440/1,
A5000, A3020 and A4000 that read, write
and make directories on a devkit hard disc, and load and save a file over
several cylinders. A machine
restored from a save state at the desktop carries on exactly as the one it was
saved from, picture and state byte for byte. A program of floating point sums has
the same results from the ROM's FPEmulator and from the FPA10. The ROM tests write pictures to
`archimedes/build/test-frames/` and `devkit/build/test-frames/`.

## Shared modules

The CPU, the debugger window and the editor debugging server are shared with the
other emulators. They are in `../common`, and [its README](../common/README.md)
describes them. The Archimedes' side of the server is `EditorHost.kt` in `host`.

## Devkit module

`devkit/src/commonMain/kotlin/arcslop/devkit` builds programs for the
Archimedes on the host. The assembler takes its instruction set from
`slop:arm`, the same table the CPU and disassembler use.

- `BasicTokeniser.kt`, `BasicKeywords.kt`: BASIC V source to the tokenised
  program BASIC keeps at PAGE (&8F00). The keyword table, with its two-byte
  tokens (&C6, &C7 and &C8 prefixes), is the ROM's own. The rules are
  BASIC's: `PRINTX` is `PRINT X`, `COUNTER` stays a name, nothing is
  tokenised after `PROC` or `FN` or in strings, line numbers after `GOTO` and
  friends are encoded, and an `ELSE` that starts a line becomes &CC.
- `Assembler.kt`, `Expression.kt`: a multi-pass assembler for the ARM2, and SWP, in the syntax of
  BASIC V's `[ ... ]`, with BASIC expressions (including `%` binary and the
  shifts `<<`, `>>` and `>>>`) and `SWI "OS_..."` names from the kernel's own
  list.
- `Adfs.kt`: writes and reads ADFS L-format (640K) discs with the old map and
  old directories, matching byte for byte what RISC OS writes, check bytes
  included.
- `AdfsE.kt`: E-format (800K) discs, with the new map (fragments, zone check)
  and the new "Nick" directories. A blank disc matches what `*Format 0 E`
  writes; RISC OS's `*CheckMap` passes the devkit's discs.
- `AdfsHardDisc.kt`: ST506 and IDE hard discs as RISC OS 2 formatted hard discs: the old
  map, new directories, and the boot block at `&C00` with the disc record
  FileCore mounts the disc by.
- `RiscOsZip.kt` (JVM): zips made on RISC OS, such as by SparkFS, read with
  each file's type, date and attributes from the Acorn extra field. It reads
  the zip itself, as SparkFS's field claims more bytes than it holds and Java
  refuses it.
- `Devkit.kt` (JVM): the `devkit` command line behind `:devkit:run` and
  `:devkit:buildPrograms`.

`archimedes/.../Typist.kt` types for `--run`, `--type` and Paste as Typing.
Pasted text is typed with the machine running flat out, without sound.
Its character map was found by typing every key into BASIC: RISC OS 3.11's UK
keyboard has `@` on Shift+2 and `"` on Shift+'.

The tests check the keyword table against the ROM, and the assembler against
the disassembler. Against the real ROM, they type a program that uses every
tokeniser rule into BASIC and compare what BASIC stores with the tokeniser's
output byte for byte. They also run BASIC and machine code from the devkit's
discs (L and E format), and read back the files those programs write.

## Host module

`host` runs a machine for a front end, and uses no Swing or AWT, so another front
end can be built on it. It contains no emulation logic. What needs no Java is in
`host/src/commonMain/kotlin/arcslop/host`, the rest in
`host/src/jvmMain/kotlin/arcslop/host`, using only the JDK.

- `Emulator.kt`: runs the machine on its own thread, a frame at a time. Other
  threads send it commands through a queue and read finished pictures. With
  sound, the blocking audio device paces it; without, it sleeps to match
  emulated time to wall time. It saves the floppies, the hard disc and the
  CMOS RAM back to their files, and takes and restores save states.
- `AudioOutput.kt`, `SoundFade.kt`: 48 kHz stereo sound from VIDC, faded in and
  out when the machine pauses, so it doesn't click.
- `ProgramDisc.kt`, `HardDiscFile.kt`: builds a source onto a floppy with the
  `devkit`, for Insert Disc, `--disc` and `--run`, and reads hard disc images.
- `StateFile.kt`: reads and writes save states (gzipped `ArcSnapshot`s), and
  knows where the state to resume from is kept.
- `Options.kt`, `Roms.kt`, `Headless.kt`: the command line, ROM loading, and the
  run without a window behind `--screenshot`, `--disassemble` and `--break`.
- `EditorHost.kt`: debugs assembler sources from an editor, for `--debug-port`.

`host` tests check that `--run` and `--break` run, that an editor can debug
`hello.asm` over a socket, that the sound fades, and that save states write
and read back, keep their discs in or out of their files, and which options
start afresh.

`desktop/src/jvmMain/kotlin/arcslop/desktop` is the Swing window around `host`:
the menus and dialogs, the picture, the key mapping, PNG screenshots and the
app icon.

## Licence

BSD 3-Clause; see [LICENSE](LICENSE) and [NOTICE](NOTICE). The RISC OS ROM is
Acorn's and is not covered by it. See [ACKNOWLEDGEMENTS](ACKNOWLEDGEMENTS.md)
for the work the emulator relies on.
