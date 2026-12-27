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
// Their packages are all slop.cpu, and :cpu:6502 and :cpu:arm both have a
// Debugger and a Disassembler, so a program can't use those two together.
include(":cpu:core", ":cpu:6502", ":cpu:arm", ":cpu:z80", ":debugger", ":dap", ":devkit")
