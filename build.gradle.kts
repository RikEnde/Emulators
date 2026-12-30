// SPDX-License-Identifier: BSD-3-Clause

// Every folder that is a build of its own. Each has these same tasks for itself
// alone, from build-logic's slop.tasks: ./gradlew :bbc-micro:fatJar
val emulators = listOf("acorn-electron", "acorn-archimedes", "bbc-micro", "commodore-64", "appleII", "zx-spectrum")
val builds = listOf("common") + emulators

tasks.register("jvmTest") {
    group = "verification"
    description = "Run the JVM tests of the shared modules and all the emulators."
    for (build in builds) dependsOn(gradle.includedBuild(build).task(":jvmTest"))
}

tasks.register<Delete>("clean") {
    group = "build"
    description = "Delete the build directories of the shared modules and all the emulators."
    for (build in builds) dependsOn(gradle.includedBuild(build).task(":clean"))
    delete("build")
}

for ((name, what) in mapOf(
    "fatJar" to "the runnable jar",
    "packageApp" to "the standalone app",
    "packageDmg" to "the macOS disk image",
)) {
    tasks.register(name) {
        group = "distribution"
        description = "Build $what of every emulator, in its desktop/build."
        for (emulator in emulators) dependsOn(gradle.includedBuild(emulator).task(":$name"))
    }
}
