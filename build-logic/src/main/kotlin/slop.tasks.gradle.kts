// SPDX-License-Identifier: BSD-3-Clause

// Tasks for a whole folder, such as acorn-electron or common: each folder's
// top-level build file applies this as id("slop.tasks"). They only call the
// modules' own tasks, and the build above the folders calls these.

tasks.register("jvmTest") {
    group = "verification"
    description = "Run the JVM tests of every module of ${rootProject.name}."
    dependsOn(subprojects.map { module -> module.tasks.named { it == "jvmTest" } })
}

tasks.register<Delete>("clean") {
    group = "build"
    description = "Delete the build directories of ${rootProject.name}."
    dependsOn(subprojects.map { module -> module.tasks.named { it == "clean" } })
    // Not a module's: reports, and the tapes and disks made from the example programs.
    delete("build", "programs/build")
}

// Only the emulators have a :desktop; common has nothing to package.
if (findProject(":desktop") != null) {
    for ((name, what) in mapOf(
        "fatJar" to "the runnable jar of ${rootProject.name}, in desktop/build/libs",
        "packageApp" to "the standalone app of ${rootProject.name}, in desktop/build/jpackage",
        "packageDmg" to "the macOS disk image of ${rootProject.name}, in desktop/build/jpackage",
    )) {
        tasks.register(name) {
            group = "distribution"
            description = "Build $what."
            dependsOn(":desktop:$name")
        }
    }
}
