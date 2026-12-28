# ZX Spectrum emulator

An emulator of the 48K Sinclair ZX Spectrum in Kotlin Multiplatform. It starts the
real ROM, shows the picture with its border, plays the beeper, takes typing, has a
debugger, and carries on where it was when you quit. There are no tapes yet.

- `spectrum`: the machine: the ULA, the memory, the keyboard, the beeper, and a
  `SpectrumMachine` that runs without a window.
- `host`: runs a Spectrum in real time with sound, the options, save states, and
  runs without a window.
- `desktop`: the window (Swing), with menus, the keyboard and the debugger.

The Z80 and the debugger window are in [`../common`](../common/README.md).

## Run it

```sh
./run.sh                              # open the emulator window
./run.sh --scale 3                    # a 1056 x 864 window
./run.sh --type 'print "HELLO"\n'     # type something
./run.sh --screenshot boot.png        # no window: start, save a PNG, exit
./run.sh --disassemble 028E-02BE      # print machine code
./run.sh --help
```

`run.sh` builds the jar if needed, then runs it. It needs a JDK 17 or newer:
`$JAVA_HOME`, else `.tools/jdk`, else `java` on the `PATH`.

| Option | Meaning |
|---|---|
| `--rom FILE` | Another 16 KiB ROM (default: the 48K Spectrum's, built in) |
| `--scale 1\|2\|3\|4` | Window size; 1 is 352 x 288 (default: 2) |
| `--state FILE` | Carry on from a state made with **Machine > Save State As...** |
| `--type TEXT` | Type TEXT once the Spectrum has started; `\n` is ENTER |
| `--keyword-keys` | Type as on a real Spectrum, where one key gives a whole keyword |
| `--break ADDR` | Stop at hex ADDR and open the debugger; repeat for more. Without a window the run ends there |
| `--screenshot FILE` | Run without a window, save a PNG of the picture, then exit |
| `--disassemble A-B` | Run without a window, then print the machine code from hex address A to B |
| `--frames N` | 50ths of a second to run before the screenshot or listing (default: 150) |
| `--no-sound` | Run without sound |
| `--log-keys` | Print each host key event and the Spectrum keys it presses |

**Machine > Save Screenshot As...** saves the picture as a PNG, and **Machine >
Sound** turns the sound off and on.

## Save states

The emulator saves the machine when you quit and carries on from there the next
time it starts. The state is kept in `~/.zx-spectrum/resume.zxstate`. **Machine >
Delete Resume State...** deletes it; nothing is saved when you quit that time, so
the next start is fresh. **Machine > Power Cycle** starts fresh too. `--type`,
`--state`, `--screenshot` and `--disassemble` don't carry on from the saved
machine; quitting the window still replaces it.

**Machine > Save State As...** saves the machine to a file you name (`.zxstate`),
and **Load State...** or `--state FILE` carries on from it.

A state holds the CPU, the RAM, the border and where the beam is. It doesn't hold
the ROM, breakpoints or keys held down. It only fits a Spectrum with the ROM it was
made with, and this version of the state format; otherwise the emulator starts
fresh and says so.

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

## What is modelled

- The Z80 with every instruction, documented or not, and its timing.
- The picture as the beam draws it, 312 lines of 224 cycles 50 times a second, so
  changes during a frame show where they would on a television.
- The border, FLASH and BRIGHT, the interrupt and the keyboard.
- The beeper, from the exact moments a program moves the loudspeaker.

Not yet: tapes, joysticks, the ULA holding up the CPU for the memory they
share, and the 128K models.

## Tests

```sh
../gradlew jvmTest
```

They run the real ROM: it must start with its copyright message, and run programs
that are typed in, with whole words and with the keyword keys. `BEEP 1,0` must be middle C for a second, and a machine that
carries on from a state must stay exactly in step with the original. The drawing of the keyboard is checked against the ROM's own
key tables.

## Licence

The emulator is under the [BSD 3-Clause License](LICENSE). The ROM isn't: Amstrad
have kindly given their permission for the redistribution of their copyrighted
material but retain that copyright. Nobody may charge for it. See
[`NOTICE`](NOTICE) and [`LICENSES/`](LICENSES/).

The names of the ROM's routines are those of *The Complete Spectrum ROM
Disassembly* by Ian Logan and Frank O'Hara.
