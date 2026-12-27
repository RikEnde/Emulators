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
        commonMain.dependencies { api("slop:6502") }
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}

// ROMs remain local inputs, never resources packaged into the library.
tasks.withType<Test>().configureEach {
    systemProperty("elkslop.romDirectory", rootProject.file("roms").absolutePath)
    systemProperty("elkslop.tapeDirectory", rootProject.file("tapes").absolutePath)
    inputs.files(listOf("os.rom", "basic.rom", "plus1.rom", "adfs.rom").map { rootProject.file("roms/$it") })
        .withPropertyName("electronRoms")
    inputs.files(rootProject.file("tapes/intro-english.uef"), rootProject.file("discs/welcome.adf"))
        .withPropertyName("electronMedia")
    testLogging { events("passed", "skipped", "failed") }
}
