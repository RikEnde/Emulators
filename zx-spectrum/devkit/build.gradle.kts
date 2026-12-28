// SPDX-License-Identifier: BSD-3-Clause

plugins {
    id("slop.kotlin")
}

// Cross-development for the Spectrum: a BASIC tokeniser, a Z80 assembler and
// tapes the ROM can load. It takes the keywords and the tape format from
// :spectrum, and the opcodes from slop:z80.
kotlin {
    jvm()

    sourceSets {
        commonMain.dependencies { api(project(":spectrum")) }
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}

tasks.withType<Test>().configureEach {
    val rom = rootProject.file("roms/48.rom")
    systemProperty("spectrum.rom", rom.absolutePath)
    systemProperty("spectrum.programs", rootProject.file("programs").absolutePath)
    inputs.file(rom).withPropertyName("spectrumRom")
    inputs.files(fileTree(rootProject.file("programs")) { include("*.bas", "*.asm") }).withPropertyName("programs")
    testLogging { events("passed", "skipped", "failed") }
}

val mainCompilation = kotlin.jvm().compilations.getByName("main")

fun JavaExec.devkitCommand() {
    mainClass.set("spectrum.devkit.DevkitKt")
    classpath(mainCompilation.output.allOutputs)
    mainCompilation.runtimeDependencyFiles?.let { classpath(it) }
    workingDir = rootProject.projectDir
}

tasks.register<JavaExec>("run") {
    group = "application"
    description = "Run the devkit command line from the project directory. Pass options with --args=\"...\"."
    devkitCommand()
}

// programs/NAME.bas or NAME.asm becomes programs/build/NAME.tap.
tasks.register<JavaExec>("buildPrograms") {
    group = "build"
    description = "Build every program in programs/ onto a tape in programs/build."
    devkitCommand()
    val programs = rootProject.file("programs")
    val output = rootProject.file("programs/build")
    inputs.files(fileTree(programs) { include("*.bas", "*.asm") }).withPropertyName("sources")
    outputs.dir(output)
    args("--all", programs.path, "-o", output.path)
}
