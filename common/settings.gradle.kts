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

rootProject.name = "common"
// :cpu holds one module per processor family, and :cpu:core, which they share.
// Their packages are all slop.cpu, and some class names are in more than one
// (Debugger, Disassembler), so a program can use only one family's module.
include(":cpu:core", ":cpu:6502", ":cpu:arm", ":debugger", ":dap", ":devkit")
