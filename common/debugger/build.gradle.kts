// SPDX-License-Identifier: BSD-3-Clause

plugins {
    id("slop.kotlin")
}

// A Swing debugger for any 6502 machine. It knows the CPU (:cpu:6502) and nothing
// else: a machine plugs in through DebugSession and DebugTarget, and passes in
// its own names for addresses. JVM-only, like :desktop.
kotlin {
    jvm()

    sourceSets {
        jvmMain.dependencies { api(project(":cpu:6502")) }
        jvmTest.dependencies { implementation(kotlin("test")) }
    }
}
