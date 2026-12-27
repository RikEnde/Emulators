// SPDX-License-Identifier: BSD-3-Clause

plugins {
    id("slop.kotlin")
}

// A Swing debugger for an ARM2 machine. It knows the CPU (slop:arm) and nothing
// else: a machine plugs in through DebugSession and DebugTarget, and passes in
// its own names for addresses and SWIs. JVM-only, like :desktop.
kotlin {
    jvm()

    sourceSets {
        jvmMain.dependencies { api("slop:arm") }
        jvmTest.dependencies { implementation(kotlin("test")) }
    }
}
