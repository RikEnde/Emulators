# ZX Spectrum emulator

An emulator of the 48K Sinclair ZX Spectrum in Kotlin Multiplatform. It starts the
real ROM, shows the picture with its border, takes typing and has a debugger.
There is no sound, tape or saving yet.

- `spectrum`: the machine: the ULA, the memory, the keyboard, and a
  `SpectrumMachine` that runs without a window.
- `host`: runs a Spectrum in real time, the options, and runs without a window.
- `desktop`: the window (Swing), with menus, the keyboard and the debugger.

The Z80 and the debugger window are in [`../common`](../common/README.md).

## Run it

```sh
./run.sh                              # open the emulator window
./run.sh --scale 3                    # a 1056 x 864 window
./run.sh --type 'p"HELLO"\n'          # type something: at the start of a line p is PRINT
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
| `--type TEXT` | Type TEXT once the Spectrum has started; `\n` is ENTER |
| `--break ADDR` | Stop at hex ADDR and open the debugger; repeat for more. Without a window the run ends there |
| `--screenshot FILE` | Run without a window, save a PNG of the picture, then exit |
| `--disassemble A-B` | Run without a window, then print the machine code from hex address A to B |
| `--frames N` | 50ths of a second to run before the screenshot or listing (default: 150) |
| `--log-keys` | Print each host key event and the Spectrum keys it presses |

## Typing

A Spectrum types a whole keyword with one key. Where BASIC expects a keyword, at
the start of a line, after a colon or after `THEN`, the cursor is a flashing `K`
and P gives `PRINT`. After that it is an `L` and P is a p. **Help > Keyboard**
shows a drawing of the keyboard with all the words.

| To get | Press |
|---|---|
| Letters, digits and symbols | Those keys |
| The white word on a key | The key, at the `K` cursor |
| The red word or symbol on a key | Ctrl (SYMBOL SHIFT) and the key |
| The green word above a key | Tab (extended mode), then the key |
| The red word below a key | Tab, then Ctrl and the key |
| BREAK | Esc |
| DELETE, cursor keys | Backspace, arrows |
| EDIT, CAPS LOCK, TRUE VIDEO, INV. VIDEO, GRAPHICS | F1, F2, F3, F4, F9 |

So this program, which prints the squares of 1 to 10,

```basic
10 FOR n=1 TO 10
20 PRINT n*n
30 NEXT n
RUN
```

is typed as `10 f n=1`, Ctrl+F, `10`, Enter, `20 p n*n`, Enter, `30 n n`, Enter, `r`, Enter.
The ROM puts in the spaces around keywords by itself.

Shift is CAPS SHIFT, so Shift with a letter is a capital. Caps Lock presses CAPS LOCK.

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

Not yet: sound, tapes, joysticks, the ULA holding up the CPU for the memory they
share, and the 128K models.

## Tests

```sh
../gradlew jvmTest
```

They run the real ROM: it must start with its copyright message, and run programs
that are typed in. The drawing of the keyboard is checked against the ROM's own
key tables.

## Licence

The emulator is under the [BSD 3-Clause License](LICENSE). The ROM isn't: Amstrad
have kindly given their permission for the redistribution of their copyrighted
material but retain that copyright. Nobody may charge for it. See
[`NOTICE`](NOTICE) and [`LICENSES/`](LICENSES/).

The names of the ROM's routines are those of *The Complete Spectrum ROM
Disassembly* by Ian Logan and Frank O'Hara.
