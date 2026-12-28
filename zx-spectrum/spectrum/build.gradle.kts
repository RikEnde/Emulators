// SPDX-License-Identifier: BSD-3-Clause

plugins {
    id("slop.kotlin")
}

kotlin {
    jvm()
    macosArm64()
    macosX64()
    linuxArm64()
    linuxX64()
    mingwX64()

    sourceSets {
        commonMain.dependencies { api("slop:z80") }
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}

// The ROM is an input of the emulator, never a resource packaged into this library.
tasks.withType<Test>().configureEach {
    val rom = rootProject.file("roms/48.rom")
    systemProperty("spectrum.rom", rom.absolutePath)
    inputs.file(rom).withPropertyName("spectrumRom")
    testLogging { events("passed", "skipped", "failed") }
}
