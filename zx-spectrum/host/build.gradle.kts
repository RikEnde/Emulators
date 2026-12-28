// SPDX-License-Identifier: BSD-3-Clause

plugins {
    id("slop.kotlin")
}

// Runs a Spectrum on the host without a window: the emulation thread, sound, tape
// and state files, options, headless runs and debugging from an editor. A front
// end such as :desktop adds the window. No AWT or Swing here.
kotlin {
    jvm()

    sourceSets {
        jvmMain.dependencies {
            api(project(":spectrum"))
            api("slop:debugger")
            api("slop:dap")
            implementation(project(":devkit"))
        }
        jvmTest.dependencies { implementation(kotlin("test")) }
    }
}

// The ROM goes in the jar, so the emulator runs from any directory; --rom FILE replaces it.
val romResources = tasks.register<Sync>("romResources") {
    from(rootProject.file("roms/48.rom")) { into("spectrum/roms") }
    into(layout.buildDirectory.dir("generated/romResources"))
}
kotlin.sourceSets.getByName("jvmMain").resources.srcDir(romResources)

tasks.withType<Test>().configureEach {
    // The tests build and run some of the example programs.
    systemProperty("spectrum.programs", rootProject.file("programs").absolutePath)
    inputs.files(fileTree(rootProject.file("programs")) { include("*.bas", "*.asm") }).withPropertyName("programs")
    testLogging { events("passed", "skipped", "failed") }
}
