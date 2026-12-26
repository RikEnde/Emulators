// SPDX-FileCopyrightText: 2026 The Elkslop contributors
// SPDX-FileCopyrightText: 2026 The Beebslop contributors
// SPDX-FileCopyrightText: 2026 The C64slop contributors
// SPDX-FileCopyrightText: 2026 The AppleIIslop contributors
// SPDX-License-Identifier: BSD-3-Clause

tasks.register("jvmTest") {
    group = "verification"
    description = "Run the JVM tests of the shared modules and all the emulators."
    val modules = mapOf(
        "common" to listOf("cpu:6502", "debugger", "dap", "devkit"),
        "acorn-electron" to listOf("electron", "host", "desktop"),
        "bbc-micro" to listOf("bbc", "host", "desktop"),
        "commodore-64" to listOf("c64", "devkit", "host", "desktop"),
        "appleII" to listOf("apple2", "devkit", "host", "desktop"),
    )
    for ((build, names) in modules) {
        for (name in names) dependsOn(gradle.includedBuild(build).task(":$name:jvmTest"))
    }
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
        for (emulator in listOf("acorn-electron", "bbc-micro", "commodore-64", "appleII")) {
            dependsOn(gradle.includedBuild(emulator).task(":desktop:$name"))
        }
    }
}
