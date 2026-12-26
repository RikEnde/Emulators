// SPDX-FileCopyrightText: 2026 The Elkslop contributors
// SPDX-FileCopyrightText: 2026 The Beebslop contributors
// SPDX-FileCopyrightText: 2026 The C64slop contributors
// SPDX-License-Identifier: BSD-3-Clause

tasks.register("jvmTest") {
    group = "verification"
    description = "Run the JVM tests of the shared modules and all the emulators."
    val modules = mapOf(
        "common" to listOf("cpu", "debugger", "dap", "devkit"),
        "acorn-electron" to listOf("electron", "host", "desktop"),
        "bbc-micro" to listOf("bbc", "host", "desktop"),
        "commodore-64" to listOf("c64", "devkit", "host", "desktop"),
    )
    for ((build, names) in modules) {
        for (name in names) dependsOn(gradle.includedBuild(build).task(":$name:jvmTest"))
    }
}
