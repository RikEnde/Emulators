// SPDX-FileCopyrightText: 2026 The Elkslop contributors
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

rootProject.name = "acorn-electron"
include(":electron", ":host", ":desktop")

// The modules shared with the other emulators: slop:cpu, slop:debugger, slop:dap and slop:devkit.
includeBuild("../common")
