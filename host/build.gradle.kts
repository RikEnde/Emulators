// SPDX-FileCopyrightText: 2026 The AppleIIslop contributors
// SPDX-License-Identifier: BSD-3-Clause

plugins {
    kotlin("multiplatform")
}

// Runs an Apple II on the host without a window: the emulation thread, sound,
// typing, media and state files, options, headless runs and debugging from an
// editor. A front end such as :desktop adds the window. No AWT or Swing here.
kotlin {
    jvm()

    sourceSets {
        commonMain.dependencies { api(project(":apple2")) }
        jvmMain.dependencies {
            api(project(":debugger"))
            api(project(":dap"))
            implementation(project(":devkit"))
        }
        commonTest.dependencies { implementation(kotlin("test")) }
        jvmTest.dependencies { implementation(project(":devkit")) }
    }
}

// The ROMs go in the jar, so the emulator runs from any directory (--roms DIR
// still overrides them). Only the ones the emulator uses: roms/ may hold others.
val romResources = tasks.register<Sync>("romResources") {
    from(rootProject.file("roms")) {
        include(
            "apple2.rom", "apple2plus.rom", "apple2e.rom", "apple2e-enhanced.rom",
            "video.rom", "video-iie.rom", "video-iie-enhanced.rom", "disk2.rom",
        )
        into("appleiislop/roms")
    }
    into(layout.buildDirectory.dir("generated/romResources"))
}
kotlin.sourceSets.getByName("jvmMain").resources.srcDir(romResources)

// Files the tests read from the repository, so Gradle reruns them when one changes.
// The ROMs already count, as resources.
tasks.withType<Test>().configureEach {
    systemProperty("appleiislop.romDirectory", rootProject.file("roms").absolutePath)
    systemProperty("appleiislop.diskDirectory", rootProject.file("disks").absolutePath)
    inputs.files(
        listOf("disks/dos33-master.dsk", "programs/greeting.asm", "programs/hello.bas", "programs/colors.asm", "programs/hcolors.asm")
            .map { rootProject.file(it) },
    ).withPropertyName("testMedia")
    testLogging { events("passed", "skipped", "failed") }
}
