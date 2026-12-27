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
include(":cpu", ":archimedes", ":debugger", ":dap", ":devkit", ":host", ":desktop")
