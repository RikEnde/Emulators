# Emulators

Two emulators of Acorn's 6502 computers in Kotlin, and the code they share:

- [`acorn-electron`](acorn-electron/README.md): Elkslop, the Acorn Electron.
- [`bbc-micro`](bbc-micro/README.md): Beebslop, the BBC Micro, Models A, B and B+, and the Master 128.
- [`common`](common/README.md): the CPU, debugger, editor debugging server and
  devkit, used by both.

```sh
acorn-electron/run.sh  # the Electron
bbc-micro/run.sh       # the BBC Micro
./gradlew jvmTest      # test everything
```

Each folder is a Gradle build of its own, and has its own README and licence
files. The build in this folder only ties them together: open this folder in an
IDE to work on all three at once.
