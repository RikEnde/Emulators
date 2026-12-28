// SPDX-License-Identifier: BSD-3-Clause

tasks.register("jvmTest") {
    group = "verification"
    description = "Run the JVM tests of the shared modules and all the emulators."
    val modules = mapOf(
        "common" to listOf("cpu:core", "cpu:6502", "cpu:arm", "cpu:z80", "debugger", "dap", "devkit"),
        "acorn-electron" to listOf("electron", "host", "desktop"),
        "acorn-archimedes" to listOf("archimedes", "devkit", "host", "desktop"),
        "bbc-micro" to listOf("bbc", "host", "desktop"),
        "commodore-64" to listOf("c64", "devkit", "host", "desktop"),
        "appleII" to listOf("apple2", "devkit", "host", "desktop"),
        "zx-spectrum" to listOf("spectrum", "host", "desktop"),
    )
    for ((build, names) in modules) {
        for (name in names) dependsOn(gradle.includedBuild(build).task(":$name:jvmTest"))
    }
}

// The same tasks as in each emulator's :desktop, for all of them at once. The Spectrum has no packages yet.
for ((name, what) in mapOf(
    "fatJar" to "the runnable jar",
    "packageApp" to "the standalone app",
    "packageDmg" to "the macOS disk image",
)) {
    tasks.register(name) {
        group = "distribution"
        description = "Build $what of every emulator, in its desktop/build."
        val emulators = listOf("acorn-electron", "acorn-archimedes", "bbc-micro", "commodore-64", "appleII")
        for (emulator in if (name == "fatJar") emulators + "zx-spectrum" else emulators) {
            dependsOn(gradle.includedBuild(emulator).task(":desktop:$name"))
        }
    }
}
