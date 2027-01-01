# Programs

Sources for the Archimedes, built by the devkit onto an ADFS disc.

- `circles.bas`: BBC BASIC V graphics in MODE 12. `./run.sh --run programs/circles.bas`
- `mandelbrot.bas`: the Mandelbrot set in MODE 9, in fixed-point integer
  arithmetic; 217 seconds on an A310 (238 with floating point instead).
  `./run.sh --run programs/mandelbrot.bas`
- `mandelbrot.asm`: the same sums, view and colours in ARM code; 19 seconds.
  `./run.sh --run programs/mandelbrot.asm`
- `mandelfp.asm`: the same in double precision, with the ARM's floating point
  instructions; on an A5000 49 seconds, or 8 with an FPA10.
  `./run.sh --run programs/mandelfp.asm --model A5000 --fpa`
- `helloworld.bas`: prints "Hello, world!". `./run.sh --run programs/helloworld.bas`
- `hello.asm`: an Absolute file in ARM code that prints and counts. `./run.sh --run programs/hello.asm`
- `noise.bas`: writes random words straight into screen memory, found with
  `OS_ReadVduVariables`, until a key is pressed. `./run.sh --run programs/noise.bas`

`../gradlew :devkit:buildPrograms` puts every `.bas` and `.asm` here on one
disc, `programs/build/programs.adl`.

## BASIC

The text of a BBC BASIC V program, as you would type it. Line numbers are
optional: lines without one are numbered in tens. Keywords are upper case, as
on the machine. The devkit stores the program exactly as BASIC would if you
typed it in, so `LIST` shows it unchanged.

As on the machine, a variable can't start with a keyword: `STEP%` is read as
`STEP` and `%`, a syntax error, and `PIX%` as `PI` and `X%`.

## Assembler

The syntax of BASIC V's inline assembler, between `[` and `]`, without the
brackets:

```
; A comment, to the end of the line (\ works too)
count = 10              ; a constant
          P% = &8000    ; where code goes (the default)
.start    MOV   R0, #count
          ADR   R1, text           ; an address, made from PC
          LDMFD R13!, {R0-R3, PC}^
          SWI   "OS_WriteC"        ; or SWI &0; "XOS_..." sets the X bit
          SWI   "OS_WriteI"+ASC"A"
.text     EQUS  "Hi" : EQUB 0      ; also EQUW, EQUD, and DCB, DCW, DCD, DCS
          ALIGN                    ; to the next word, before more code
```

- Every ARM2 instruction, with conditions and the `S`, `P`, `B` and `T`
  suffixes, stack (`FD`, `ED`, `FA`, `EA`) and plain (`IA`, `IB`, `DA`, `DB`)
  block transfer modes, `!` and `^`. Registers are `R0`-`R15`, `PC`, `LR` and `SP`.
  `SWP` and `SWPB` too, for the ARM250 and ARM3 machines; on an ARM2 they are undefined.
- The floating point instructions, which work on every machine, in software or by
  an FPA10 (see [The FPA10](../README.md#the-fpa10)). Registers are `F0`-`F7`:

  ```
          LDFD  F0, [R1], #8       ; S, D, E or P for the format in memory
          LDFD  F1, half
          ADFD  F2, F0, #0.5       ; constants: 0, 1, 2, 3, 4, 5, 0.5 and 10
          MUFEQSZ F2, F2, F1       ; condition, precision (S, D, E), rounding (P, M, Z)
          CMF   F2, #0
          FIX   R0, F2             ; and FLTD F0, R0
          SFMFD F4, 4, [R13]!      ; F4-F7 on the stack
  .half   EQUFD 0.5                ; also EQUFS, and DCFS and DCFD
  ```

  A precision is always needed, except for `FIX` and the compares.
- Operands are BASIC expressions: `&` hex, `%` binary, `ASC"A"`, `DIV`, `MOD`,
  `AND`, `OR`, `EOR`, `<<`, `>>`, `>>>` and labels, before or after.
- The SWI names are the kernel's (`OS_...`). For others, such as Wimp SWIs, use
  the number.

Code that starts at &8000 becomes an Absolute file, which `*Run` loads at
&8000 and runs as an application; it should end with `SWI "OS_Exit"`. Code
elsewhere keeps its load and execution addresses (`--exec` names where it
starts).

## Machine code from other tools

Code built by another assembler or compiler goes on the disc as it is. The file
holds only the code, so give its load address after an `@`: `code.bin@8000`
loads `code.bin` at &8000, as an Absolute file; `code.bin@9000` keeps &9000 as
its load and execution address (`--exec` names another start). It works
wherever a source does: `./run.sh --run code.bin@8000`, `--disc`, Insert Disc,
Run Program and the devkit command.

## The devkit command

```
../gradlew :devkit:run --args="--help"
```

```
Usage: devkit [options] FILE...
  -o FILE         The disc image to write (default: the first file's name, with
                  .adl or .adf for the format)
  --format F      L: 640K, old map, .adl (the default); E: 800K, new map, .adf
  --zip FILE      Put the contents of a zip made on RISC OS (such as by SparkFS)
                  on the disc, keeping file types, dates and directories
  --name NAME     The name on disc, up to 10 characters (one file only)
  --exec ADDR     Where machine code starts: a label or hex address (one source
                  or .bin only; default: its first byte)
  --title NAME    The disc's name (default: Archimedes)
  --boot N        The boot option, as *Opt 4,N (default: 0)
  --symbols       Print the labels and constants of each assembled source
  --all DIR       Put every source in DIR on one disc (default -o: DIR/build/programs.adl)
  --list FILE     List the files on a disc image
```

Files that aren't sources go on the disc as they are: `NAME,xxx` gets file
type `xxx`, as RISC OS names files on other systems; `.txt` is Text,
`code.bin@ADDR` is machine code loaded at ADDR, and anything else Data. The discs are L format (640K) by default, which RISC OS
3.11 reads and writes, in `.adl` images with the sides interleaved track by
track. `--format E` makes 800K discs with the new map, in `.adf` images, for
more than fits on an L disc.
