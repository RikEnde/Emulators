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

rootProject.name = "commodore-64"
include(":c64", ":devkit", ":host", ":desktop")

// The modules shared with the other emulators: slop:6502, slop:debugger and slop:dap.
includeBuild("../common")
