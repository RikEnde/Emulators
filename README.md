# Emulators

Three emulators of 6502 computers in Kotlin, and the code they share:

- [`acorn-electron`](acorn-electron/README.md): Elkslop, the Acorn Electron.
- [`bbc-micro`](bbc-micro/README.md): Beebslop, the BBC Micro, Models A, B and B+, and the Master 128.
- [`commodore-64`](commodore-64/README.md): C64slop, the Commodore 64, PAL and NTSC, with a 1541 disk drive.
- [`common`](common/README.md): the CPU, debugger and editor debugging server,
  used by all three, and the devkit for the two Acorns.

```sh
acorn-electron/run.sh  # the Electron
bbc-micro/run.sh       # the BBC Micro
commodore-64/run.sh    # the Commodore 64
./gradlew jvmTest      # test everything
./gradlew fatJar       # a runnable jar of each emulator, in its desktop/build/libs
./gradlew packageApp   # a standalone app of each, in its desktop/build/jpackage
```

Each folder is a Gradle build of its own, and has its own README and licence
files. The build in this folder only ties them together: open this folder in an
IDE to work on everything at once.
