// SPDX-FileCopyrightText: 2026 The Beebslop contributors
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

rootProject.name = "bbc-micro"
include(":bbc", ":host", ":desktop")

// The modules shared with the other emulators: slop:6502, slop:debugger, slop:dap and slop:devkit.
includeBuild("../common")
