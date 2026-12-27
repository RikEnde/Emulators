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

rootProject.name = "arcslop"
include(":archimedes", ":debugger", ":dap", ":devkit", ":host", ":desktop")

// The modules shared with the other emulators; so far only the CPU, slop:arm, comes from there.
includeBuild("../common")
