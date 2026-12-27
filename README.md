# Emulators

Emulators of four 6502 computers and the ARM-based Archimedes in Kotlin, and
the code they share:

- [`acorn-electron`](acorn-electron/README.md): the Acorn Electron.
- [`acorn-archimedes`](acorn-archimedes/README.md): the Acorn Archimedes, A305 to
  A440/1 and the A3000, with RISC OS 3.11.
- [`bbc-micro`](bbc-micro/README.md): the BBC Micro, Models A, B and B+, and the Master 128.
- [`commodore-64`](commodore-64/README.md): the Commodore 64, PAL and NTSC, with a 1541 disk drive.
- [`appleII`](appleII/README.md): the Apple II, II Plus and IIe, with Disk II drives.
- [`common`](common/README.md): the CPUs, 6502 and ARM2; the debugger and editor
  debugging server used by the four 6502 machines; and the devkit for the
  Electron and BBC Micro. The Archimedes still has its own debugger, debugging
  server and devkit.

The apps, their jars and the Kotlin packages have names of their own: Elkslop
(Electron), Arcslop (Archimedes), Beebslop (BBC Micro), C64slop (Commodore 64)
and AppleIIslop (Apple II).

```sh
acorn-electron/run.sh    # the Electron
acorn-archimedes/run.sh  # the Archimedes
bbc-micro/run.sh         # the BBC Micro
commodore-64/run.sh      # the Commodore 64
appleII/run.sh           # the Apple II
./gradlew jvmTest        # test everything
./gradlew fatJar         # a runnable jar of each emulator, in its desktop/build/libs
./gradlew packageApp     # a standalone app of each, in its desktop/build/jpackage
```

Each folder is a Gradle build of its own, and has its own README and licence
files. The build in this folder only ties them together: open this folder in an
IDE to work on everything at once. The Gradle wrapper is only here; run it as
`../gradlew` in a folder to build just that one.

The versions are the same everywhere: Gradle's is in
`gradle/wrapper/gradle-wrapper.properties`, and `build-logic` sets Kotlin's and
the oldest Java the jars run on, 17.
