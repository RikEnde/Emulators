# Emulators

Emulators of four 6502 computers, the ARM-based Archimedes and the Z80-based ZX
Spectrum in Kotlin, and the code they share:

- [`acorn-electron`](acorn-electron/README.md): the Acorn Electron.
- [`acorn-archimedes`](acorn-archimedes/README.md): the Acorn Archimedes, A305 to
  A440/1 and the A3000, the A540 and A5000, and the A3010, A3020 and A4000, with
  RISC OS 3.11.
- [`bbc-micro`](bbc-micro/README.md): the BBC Micro, Models A, B and B+, and the Master 128.
- [`commodore-64`](commodore-64/README.md): the Commodore 64, PAL and NTSC, with a 1541 disk drive.
- [`appleII`](appleII/README.md): the Apple II, II Plus and IIe, with Disk II drives.
- [`zx-spectrum`](zx-spectrum/README.md): the 48K Sinclair ZX Spectrum, with tapes and joysticks.
- [`common`](common/README.md): the CPUs, 6502, ARM2, ARM250 and ARM3, and Z80; the debugger that
  all six use, and the editor debugging server; and the devkit for the Electron
  and BBC Micro.

Each jar is named after its folder. The Kotlin packages and the folders that
saved states and settings are kept in still have older names: `elkslop`
(Electron), `arcslop` (Archimedes), `beebslop` (BBC Micro), `c64slop`
(Commodore 64) and `appleiislop` (Apple II). The Spectrum's package is `spectrum`
and its folder `~/.zx-spectrum`.

To start an emulator, or run a program, tape or disc on it:

```sh
./run.sh electron                                    # just the Electron
./run.sh electron acorn-electron/programs/hello.bas  # a BASIC program
./run.sh bbc bbc-micro/discs/welcome.ssd             # a disc
./run.sh c64 commodore-64/disks/trex64.d64           # a disk
./run.sh --help                                      # the emulators and the files each takes
```

`run.sh` picks the emulator's options from the file's extension and passes on any
others, such as `--scale 2`. It uses the `run.sh` in each emulator's folder,
which works on its own too.

```sh
./gradlew jvmTest        # test everything
./gradlew fatJar         # a runnable jar of each emulator, in its desktop/build/libs
./gradlew clean          # delete all the build directories
./gradlew packageApp     # a standalone app of each, in its desktop/build/jpackage
./gradlew packageDmg     # a macOS disk image of each, in the same place
```

Put a folder's name in front to do the same for that folder alone. `common` has
only `jvmTest` and `clean`:

```sh
./gradlew :bbc-micro:jvmTest
./gradlew :acorn-electron:packageDmg
./gradlew :common:clean
```

Each folder is a Gradle build of its own, and has its own README and licence
files. The build in this folder only ties them together: open this folder in an
IDE to work on everything at once. The Gradle wrapper is only here; run it as
`../gradlew` in a folder to build just that one.

The versions are the same everywhere: Gradle's is in
`gradle/wrapper/gradle-wrapper.properties`, and `build-logic` sets Kotlin's and
the oldest Java the jars run on, 17.
