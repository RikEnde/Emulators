// SPDX-FileCopyrightText: 2026 The Elkslop contributors
// SPDX-FileCopyrightText: 2026 The Beebslop contributors
// SPDX-License-Identifier: BSD-3-Clause

plugins {
    kotlin("multiplatform")
}

// Cross-development for the BBC Micro and Electron: a BBC BASIC tokeniser, a 6502
// assembler in the BASIC inline assembler's syntax, and a writer for UEF tapes the
// OS can load. It knows the CPU's opcodes (:cpu:6502) and nothing of the emulators,
// whose :host modules run its command line and test its tapes on the real ROMs.
kotlin {
    jvm {
        // Java 17 bytecode and API, whichever JDK runs the build, so the jar runs on 17+.
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
            freeCompilerArgs.add("-Xjdk-release=17")
        }
    }

    sourceSets {
        commonMain.dependencies { implementation(project(":cpu:6502")) }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

// The keyword table is checked against the BASIC II ROM; both emulators have the same one.
val basicRom = rootProject.file("../acorn-electron/roms/basic.rom")
tasks.withType<Test>().configureEach {
    systemProperty("slop.basicRom", basicRom.absolutePath)
    inputs.file(basicRom).withPropertyName("basicRom")
    testLogging { events("passed", "skipped", "failed") }
}
