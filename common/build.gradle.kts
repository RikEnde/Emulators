// SPDX-License-Identifier: BSD-3-Clause

plugins {
    id("slop.kotlin") apply false
    id("slop.tasks")
}

// The emulators ask for these modules as slop:6502 and so on, and Gradle builds
// them from here, because each emulator's settings include this build.
subprojects { group = "slop" }

// :cpu only holds other modules, so it has no clean of its own.
tasks.named<Delete>("clean") { delete("cpu/build") }
