// SPDX-License-Identifier: BSD-3-Clause

pluginManagement {
    includeBuild("../build-logic")
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories { mavenCentral() }
}

rootProject.name = "zx-spectrum"
include(":spectrum", ":devkit", ":host", ":desktop")

// The modules shared with the other emulators: slop:z80, slop:debugger and slop:dap.
includeBuild("../common")
