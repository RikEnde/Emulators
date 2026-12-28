# Programs

Sources for the Spectrum, built on the host by the `devkit` module. Each one goes
on a tape, a TAP file, that `LOAD ""` loads and runs.

| File | What it is |
|------|------------|
| `hello.bas` | BASIC: a loop, colours, a subroutine and two beeps |
| `greeting.asm` | Z80 assembler: prints a message through the ROM |
| `stripes.asm` | Z80 assembler: moving stripes in the border, timed to the cycle; a key goes back to BASIC |
| `mandelbrot.asm` | Z80 assembler: the Mandelbrot set in all eight colours, choosing each cell's two from what it holds; 16-bit fixed point; a little over a minute at real speed, then a key goes back to BASIC |

Git tracks only these examples and this README. Programs you add here, and the
tapes built from them, stay local. To share one, add an exception for it to
`.gitignore` or use `git add -f`.

Run one on the emulator, which builds it, loads it and runs it:

```sh
./run.sh --run programs/hello.bas
```

Or build every source here into `programs/build/NAME.tap`:

```sh
../gradlew :devkit:buildPrograms
```

**Tape > Insert Tape** takes sources too.

## BASIC: `.bas`

Sinclair BASIC with its words typed in full, in capitals or not. The same rules
decide what is a word as when you type in the emulator, so a variable can't
have the name of a function or of a word like `to`, `at` or `line`.

Line numbers are optional. A line without one is numbered 10 more than the line
before, starting at 10, so give a number only to the lines a `GO TO` or `GO SUB`
goes to. Numbers must go up, to at most 9999. Blank lines are skipped, and so are
the spaces before a line and after its number.

The characters are ASCII's, with `£`, `↑` (or `^`) and `©`. For colours inside a string use
`INK` and `PAPER`, or `CHR$`. The devkit doesn't check the syntax: a line with a
mistake stops the program when it runs, with an error message.

## Assembler: `.asm`

Zilog's syntax, as in most books and magazines:

```
print   EQU $10             ; a constant
        ORG $8000           ; where the code goes
start   LD HL,text          ; a label, then an instruction
loop    LD A,(HL)
        OR A
        RET Z
        RST print
        INC HL
        JR loop
text    DEFB "HELLO", 13, 0
```

- A label starts its line, as `loop` or `loop:`. It can't be the name of an
  instruction, a directive, a register or a condition. `name EQU value`, or
  `name = value`, sets a constant. Instructions don't need to be indented.
- One statement a line. `;` starts a comment to the end of the line.
- Numbers are decimal, hex after `$` or `#`, or binary after `%`; `'A'` is a
  character's code. `$` on its own is the address of the statement. Operands are
  expressions: `+` `-` `*` `/`, `&` `|` `^` (and, or, exclusive or), `<<` `>>`, `~`
  (not) and brackets. `<` and `>` in front take the low and high byte of the whole
  expression: `LD A,<text`.
- An operand that is in brackets as a whole is memory or a port, as in
  `LD A,(text)`.
- `DEFB` (or `DB`, `DEFM`, `DM`) stores bytes and strings; write a quote inside a
  string as `""`. `DEFW` (`DW`) stores 16-bit words, low byte first, and `DEFS`
  (`DS`) a number of zeros, or of the byte after it: `DEFS 10,$FF`.
- `ORG` can come again, for another block further on. The space between goes on
  the tape too, so keep blocks close together.
- Labels and constants are case sensitive, and nothing else is.
- Labels can be used before they are defined, but not in an `ORG` or `DEFS`.
- The undocumented instructions work too, such as `SLL B`, `LD A,IXH` and `OUT (C),0`.

The tape starts with a line of BASIC that keeps BASIC's own memory below the code
with `CLEAR`, loads the code and starts it with `RANDOMIZE USR`. It starts at its
first byte, so put the entry point first, or give another with `--exec`. It may
end with `RET` to go back to BASIC, as long as it leaves IY as it was. Code from
`$8000` on runs at full speed: the ULA holds the CPU up in the memory below that.

## Machine code from other tools: `.bin`

A file that holds only machine code needs its load address, in hex, after its
name: `game.bin@8000`. `--run`, `--tape` and the `devkit` command take them;
`:devkit:buildPrograms` skips them, as their names on their own don't give the
address.

## The `devkit` command

`:devkit:buildPrograms` runs the `devkit` command line on this directory. To run
it yourself, for example to put several programs on one tape:

```sh
../gradlew :devkit:run --args="-o build/both.tap programs/hello.bas programs/greeting.asm"
```

```
Usage: devkit [options] SOURCE...
  -o FILE         The tape to write (default: the first source's name, .tap)
  --name NAME     The name on tape, up to 10 characters (one source only)
  --exec ADDR     Where machine code starts: a label or hex address
                  (one source only; default: its first byte)
  --symbols       Print the labels and constants of each assembled source
  --all DIR       Build each source in DIR onto its own tape, in the -o directory
```

`--symbols` lists each label's address, ready for the emulator's `--break`.
