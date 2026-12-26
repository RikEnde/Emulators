// SPDX-FileCopyrightText: 2026 The AppleIIslop contributors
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

rootProject.name = "appleII"
include(":apple2", ":devkit", ":host", ":desktop")

// The modules shared with the other emulators: slop:6502, slop:debugger and slop:dap.
includeBuild("../common")
