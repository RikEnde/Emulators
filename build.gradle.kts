// SPDX-License-Identifier: BSD-3-Clause

// Every folder that is a build of its own, with its modules.
val modules = mapOf(
    "common" to listOf("cpu:core", "cpu:6502", "cpu:arm", "cpu:z80", "debugger", "dap", "devkit"),
    "acorn-electron" to listOf("electron", "host", "desktop"),
    "acorn-archimedes" to listOf("archimedes", "devkit", "host", "desktop"),
    "bbc-micro" to listOf("bbc", "host", "desktop"),
    "commodore-64" to listOf("c64", "devkit", "host", "desktop"),
    "appleII" to listOf("apple2", "devkit", "host", "desktop"),
    "zx-spectrum" to listOf("spectrum", "devkit", "host", "desktop"),
)

tasks.register("jvmTest") {
    group = "verification"
    description = "Run the JVM tests of the shared modules and all the emulators."
    for ((build, names) in modules) {
        for (name in names) dependsOn(gradle.includedBuild(build).task(":$name:jvmTest"))
    }
}

tasks.register<Delete>("clean") {
    group = "build"
    description = "Delete the build directories of the shared modules and all the emulators."
    for ((build, names) in modules) {
        for (name in names) dependsOn(gradle.includedBuild(build).task(":$name:clean"))
        // Not a module's: reports, and the tapes and disks made from the example programs.
        delete("$build/build", "$build/programs/build")
    }
    delete("build", "common/cpu/build")
}

// The same tasks as in each emulator's :desktop, for all of them at once.
for ((name, what) in mapOf(
    "fatJar" to "the runnable jar",
    "packageApp" to "the standalone app",
    "packageDmg" to "the macOS disk image",
)) {
    tasks.register(name) {
        group = "distribution"
        description = "Build $what of every emulator, in its desktop/build."
        for (emulator in listOf("acorn-electron", "acorn-archimedes", "bbc-micro", "commodore-64", "appleII", "zx-spectrum")) {
            dependsOn(gradle.includedBuild(emulator).task(":desktop:$name"))
        }
    }
}
