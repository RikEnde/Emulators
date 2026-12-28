# ZX Spectrum emulator

An emulator of the 48K Sinclair ZX Spectrum in Kotlin Multiplatform. It starts the
real ROM, shows the picture with its border, plays the beeper, loads and saves
tapes, takes typing and a joystick, has a debugger, and carries on where it was
when you quit.

- `spectrum`: the machine: the ULA, the memory, the keyboard, the beeper, the
  tape recorder, joysticks and snapshots, and a `SpectrumMachine` that runs
  without a window.
- `devkit`: a BASIC tokeniser and a Z80 assembler that make tapes on the host; see
  [`programs`](programs/README.md).
- `host`: runs a Spectrum in real time with sound, the options, tape files, save
  states, debugging from an editor, and runs without a window.
- `desktop`: the window (Swing), with menus, the keyboard and the debugger.

The Z80, the debugger window and the editor debugging server are in
[`../common`](../common/README.md).

## Run it

```sh
./run.sh                              # open the emulator window
./run.sh --scale 3                    # a 1056 x 864 window
./run.sh --run game.tap               # load a tape and run it
./run.sh --run programs/hello.bas     # build, load and run a source
./run.sh --state game.z80             # carry on from a snapshot
./run.sh --type 'print "HELLO"\n'     # type something
./run.sh --screenshot boot.png        # no window: start, save a PNG, exit
./run.sh --disassemble 028E-02BE      # print machine code
./run.sh --help
```

`run.sh` builds the jar if needed, then runs it. It needs a JDK 17 or newer:
`$JAVA_HOME`, else `.tools/jdk`, else `java` on the `PATH`.
To run without Gradle or Java installed, see [Standalone app](#standalone-app).

| Option | Meaning |
|---|---|
| `--rom FILE` | Another 16 KiB ROM (default: the 48K Spectrum's, built in) |
| `--scale 1\|2\|3\|4` | Window size; 1 is 352 x 288 (default: 2) |
| `--run FILE` | Put a tape (`.tap` or `.tzx`) in the recorder, load it and run it. A BASIC (`.bas`) or assembler (`.asm`) source is built onto a tape first, and so is machine code with its load address in hex, as in `code.bin@8000` |
| `--tape FILE` | Only put it in the recorder |
| `--real-tape-speed` | Load at the speed of a real tape recorder, not as fast as possible |
| `--joystick TYPE` | The arrow keys, Space and Enter work as a joystick: `kempston`, `sinclair1`, `sinclair2` or `cursor` (default: none) |
| `--state FILE` | Carry on from a state made with **Machine > Save State As...**, or a `.z80` or `.sna` snapshot |
| `--type TEXT` | Type TEXT once the Spectrum has started; `\n` is ENTER |
| `--keyword-keys` | Type as on a real Spectrum, where one key gives a whole keyword |
| `--break ADDR` | Stop at hex ADDR and open the debugger; repeat for more. Without a window the run ends there |
| `--debug-port N` | Let an editor debug `.asm` sources over the Debug Adapter Protocol on port N of this computer; 0 picks a free one. See [Debugging in IntelliJ and other editors](#debugging-in-intellij-and-other-editors) |
| `--screenshot FILE` | Run without a window, save a PNG of the picture, then exit |
| `--disassemble A-B` | Run without a window, then print the machine code from hex address A to B |
| `--frames N` | 50ths of a second to run before the screenshot or listing (default: 150). The run goes on while a tape loads or there is more to type, and a second after |
| `--no-sound` | Run without sound |
| `--log-keys` | Print each host key event and the Spectrum keys it presses |

**Machine > Save Screenshot As...** saves the picture as a PNG, and **Machine >
Sound** turns the sound off and on.

## Tapes

**Tape > Insert Tape...** (Cmd+O on macOS, Ctrl+Shift+O elsewhere) puts a TAP or TZX
file in the recorder, or a source built onto a tape. Then type `load ""`, or choose
**Type LOAD ""** (Cmd+L or Ctrl+Shift+L). The title shows which block is playing.

A real tape has to be started and stopped by hand. Here it plays while a
program listens to it, the ROM or a loader of its own, and stops before the next
block when nobody does. Turn off **Start and Stop by Itself** to use **Play** and
**Stop** yourself, for a loader that this doesn't recognise. **Rewind** goes back to
the start.

Tapes load as fast as your computer can, without sound. Turn off **Load Fast**, or
start with `--real-tape-speed`, to see and hear the stripes for as long as in 1982.
The Spectrum's own loading routines run either way, so programs with fast loaders or
protection work too, and can't tell the difference.

`SAVE "name"` needs no preparation: press a key when BASIC says to start the tape.
What a program saves goes at the end of the tape that is in, or on a new one, and
`VERIFY` or `LOAD` can read it back after **Rewind**. This never changes a file:
**Save Tape As...** writes one, as TAP, or as TZX if the tape has blocks that TAP
can't hold. Only saving at the ROM's speed is recorded.

TZX blocks of all kinds in common use work: standard, turbo, tones, pulses, pure data,
samples, pauses, loops and jumps. A tape with a compressed recording (CSW), generalized
data or a call sequence is refused, with a message that says which it has.

## Joystick

A Spectrum has no socket for a joystick, so there were several kinds of interface,
and games ask which you have. Choose the same one under **Joystick**, or with
`--joystick`:

| Type | What a game sees |
|---|---|
| Kempston | Port `$1F` |
| Sinclair 1 | The keys 6, 7, 8, 9 and 0: left, right, down, up and fire |
| Sinclair 2 | The keys 1, 2, 3, 4 and 5 in that order |
| Cursor | The keys 5, 6, 7, 8 and 0: left, down, up, right and fire. Also called Protek or AGF |

The arrow keys move the joystick, and Space and Enter fire. Those two also stay the
Spectrum's own keys. With **None** the arrows are the cursor keys, for BASIC.

## Save states

The emulator saves the machine when you quit and carries on from there the next
time it starts. The state is kept in `~/.zx-spectrum/resume.zxstate`. **Machine >
Delete Resume State...** deletes it; nothing is saved when you quit that time, so
the next start is fresh. **Machine > Power Cycle** starts fresh too. `--type`,
`--state`, `--screenshot` and `--disassemble` don't carry on from the saved
machine, and nor do `--run`, `--tape` and `--debug-port`; quitting the window still
replaces it.

**Machine > Save State As...** saves the machine to a file you name (`.zxstate`),
and **Load State...** or `--state FILE` carries on from it.

A state holds the CPU, the RAM, the border, where the beam is, and the tape. It
doesn't hold the ROM, breakpoints or keys held down. It only fits a Spectrum with the ROM it was
made with, and this version of the state format; otherwise the emulator starts
fresh and says so.

Both also take snapshots, for other emulators: name the file `.z80` when you save.
Load State reads `.z80` files of all three versions, and `.sna`, as long as they are of a
48K Spectrum. A snapshot has no tape in it, so the one in the recorder stays there,
rewound.

## Typing

Type as on any computer:

```basic
10 for n=1 to 10
20 print n*n
30 next n
run
```

Capitals or not doesn't matter. When you press Enter the emulator turns the words
into Spectrum keywords, and `list` shows them in capitals. `goto`, `gosub`, `cont`
and `rand` work too. A variable can't have the name of a function or of a word like
`to`, `at` or `line`.

| To get | Press |
|---|---|
| Letters, digits and symbols | Those keys |
| BREAK | Esc |
| DELETE, cursor keys | Backspace, arrows |
| EDIT, CAPS LOCK, TRUE VIDEO, INV. VIDEO, GRAPHICS | F1, F2, F3, F4, F9 |

Shift is CAPS SHIFT and Ctrl is SYMBOL SHIFT, for games that use them. If a line has
a mistake the ROM shows a flashing `?` there and waits for you to correct it. A
keyword is one character now, so Backspace takes it out whole.

### As on the real machine

A real 48K Spectrum has no such typing: one key gives a whole keyword. Turn off
**Keys > Type Words in Full**, or start with `--keyword-keys`, to have it that way.
Where BASIC expects a keyword, at the start of a line, after a colon or after
`THEN`, the cursor is a flashing `K` and P gives `PRINT`. After that it is an `L`
and P is a p. **Help > Keyboard** shows a drawing of the keyboard with all the words.

| To get | Press |
|---|---|
| The white word on a key | The key, at the `K` cursor |
| The red word or symbol on a key | Ctrl (SYMBOL SHIFT) and the key |
| The green word above a key | Tab (extended mode), then the key |
| The red word below a key | Tab, then Ctrl and the key |

The program above is then `10 f n=1`, Ctrl+F, `10`, Enter, `20 p n*n`, Enter,
`30 n n`, Enter, `r`, Enter. The words with Ctrl and Tab also work while words are
typed in full.

## Debugger

**Debug > Debugger...** (Cmd+B on macOS, Ctrl+Shift+B elsewhere) opens a window on
the running machine with the code around the PC, the registers, the stack, the
breakpoints and a memory dump. It has the names of the ROM's routines and the
system variables: Go to takes `KEY-SCAN` or `CHARS`, or an address in hex. Click
the left edge of a line to set a breakpoint.

### Debugging in IntelliJ and other editors

With `--debug-port`, an editor that speaks the
[Debug Adapter Protocol](https://microsoft.github.io/debug-adapter-protocol/)
can debug an `.asm` source on the Spectrum: breakpoints in the source, stepping by
line, and the registers, labels and constants when it stops.

To set up IntelliJ, once:

1. Install the LSP4IJ plugin (0.31 or later).
2. In Settings | Build, Execution, Deployment | Debugger | Debug Adapter
   Protocol, add a debug adapter named `ZX Spectrum`. On its Server tab:
   - Command: `./run.sh --debug-port 0` (0 picks any free port)
   - Log pattern before proceeding:
     `DAP server listening at: ${address}:${port}`
3. On its Mappings tab, add the file name pattern `*.asm`, with language id
   `z80`. Without it, IntelliJ doesn't allow breakpoints in the source.
4. Add a run configuration of the type Debug Adapter Protocol that uses the
   `ZX Spectrum` adapter. On its Configuration tab:
   - Working directory: this folder
   - File: the source to debug, such as `programs/greeting.asm`
   - Debug Mode: Launch
   - DAP parameters: `{"type": "zx-spectrum", "request": "launch", "program": "${file}"}`

Then click in the gutter of the source to set a breakpoint, and debug that
configuration. It starts the emulator, builds the source, and loads it from tape
as `--run` does. What the program prints is on the Spectrum's screen.

Other editors can start `./run.sh --debug-port 4711`, wait for the
`DAP server listening` line, connect to that port and send a `launch`
request with the source as `program`, and `"stopOnEntry": true` to stop at its
first instruction. The server listens on this computer only, for one editor at
a time.

A step runs the whole source line. Calls to code without source, such as the
ROM, are stepped over. Evaluate takes a register, a label, a constant or an address
such as `$8010`.

## What is modelled

- The Z80 with every instruction, documented or not, and its timing.
- The picture as the beam draws it, 312 lines of 224 cycles 50 times a second, so
  changes during a frame show where they would on a television.
- The border, FLASH and BRIGHT, the interrupt and the keyboard.
- The ULA holding up the CPU when both want the memory below `$8000` or the ULA's
  port, and the byte it leaves on the bus, which some games read.
- The beeper, from the exact moments a program moves the loudspeaker.
- The tape as a signal, pulse by pulse, in both directions.
- Kempston, Sinclair and cursor joysticks.

Not modelled: the 128K models, printers, the Interface 1 and its Microdrives, and
the "snow" on the picture when the I register points to the memory below `$8000`.

## Tests

```sh
../gradlew jvmTest
```

They run the real ROM: it must start with its copyright message, and run programs
that are typed in, with whole words and with the keyword keys. `BEEP 1,0` must be middle C for a second, and a machine that
carries on from a state must stay exactly in step with the original. The drawing of the keyboard is checked against the ROM's own
key tables. The ROM must load, save and verify tapes, and store typed lines just as the devkit's
tokeniser does. The example programs are built, loaded and run, and an editor's part is
played over a socket to debug one.

## Standalone app

```sh
../gradlew :desktop:packageApp   # desktop/build/jpackage/app-image/ZX Spectrum.app
../gradlew :desktop:packageDmg   # desktop/build/jpackage/dmg/ZX Spectrum-1.0.0.dmg
```

These build an app that needs neither Gradle nor Java: jpackage bundles a trimmed
Java runtime. It has the ROM in it, with its licence, so nobody may charge for the app
either.

jpackage only builds for the OS it runs on, so `packageDmg` works on macOS only;
on Windows and Linux, `packageApp` makes an app folder with the same contents.
It needs a JDK 17 or newer. The app is unsigned (jpackage signs it ad hoc), so on first
launch macOS refuses to open it by double-click: right-click it, choose
**Open**, then **Open** again.

## Licence

The emulator is under the [BSD 3-Clause License](LICENSE). The ROM isn't: Amstrad
have kindly given their permission for the redistribution of their copyrighted
material but retain that copyright. Nobody may charge for it. See
[`NOTICE`](NOTICE) and [`LICENSES/`](LICENSES/).

The names of the ROM's routines are those of *The Complete Spectrum ROM
Disassembly* by Ian Logan and Frank O'Hara.
