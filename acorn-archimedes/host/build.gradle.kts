// SPDX-FileCopyrightText: 2026 The Arcslop contributors
// SPDX-License-Identifier: BSD-3-Clause

plugins {
    kotlin("multiplatform")
}

// Runs an Archimedes on the host without a window: the emulation thread, sound,
// typing, disc and state files, options, headless runs and debugging from an
// editor. A front end such as :desktop adds the window. No AWT or Swing here.
kotlin {
    jvm()

    sourceSets {
        commonMain.dependencies { api(project(":archimedes")) }
        jvmMain.dependencies {
            api(project(":debugger"))
            api(project(":dap"))
            api(project(":devkit"))
        }
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}

// The ROM goes in the jar, so the emulator runs from any directory (--roms DIR
// still overrides it).
val romResources = tasks.register<Sync>("romResources") {
    from(rootProject.file("roms")) {
        include("riscos311.rom")
        into("arcslop/roms")
    }
    into(layout.buildDirectory.dir("generated/romResources"))
}
kotlin.sourceSets.getByName("jvmMain").resources.srcDir(romResources)

tasks.withType<Test>().configureEach {
    systemProperty("arcslop.romDirectory", rootProject.file("roms").absolutePath)
    testLogging { events("passed", "skipped", "failed") }
}
