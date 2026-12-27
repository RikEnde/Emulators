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

rootProject.name = "acorn-archimedes"
include(":archimedes", ":devkit", ":host", ":desktop")

// The modules shared with the other emulators: slop:arm, slop:debugger and slop:dap.
includeBuild("../common")
