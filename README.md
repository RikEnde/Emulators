# Emulators

Two emulators of Acorn's 6502 computers in Kotlin, and the code they share:

- [`elkslop`](elkslop/README.md): the Acorn Electron.
- [`beebslop`](beebslop/README.md): the BBC Micro, Models A, B and B+, and the Master 128.
- [`common`](common/README.md): the CPU, debugger, editor debugging server and
  devkit, used by both.

```sh
elkslop/run.sh       # the Electron
beebslop/run.sh      # the BBC Micro
./gradlew jvmTest    # test everything
```

Each folder is a Gradle build of its own, and has its own README and licence
files. The build in this folder only ties them together: open this folder in an
IDE to work on all three at once.
