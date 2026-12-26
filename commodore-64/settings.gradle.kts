// SPDX-FileCopyrightText: 2026 The C64slop contributors
// SPDX-License-Identifier: BSD-3-Clause

pluginManagement {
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
