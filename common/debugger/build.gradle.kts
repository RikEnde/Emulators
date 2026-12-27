// SPDX-License-Identifier: BSD-3-Clause

plugins {
    id("slop.kotlin")
}

// A Swing debugger for any machine. It knows no CPU itself, only what each CPU's
// module tells it through :cpu:core's CpuDebugger and CpuView. A machine plugs in
// through DebugSession and DebugTarget, and passes in its own names for
// addresses. The tests debug a 6502. JVM-only, like :desktop.
kotlin {
    jvm()

    sourceSets {
        jvmMain.dependencies { api(project(":cpu:core")) }
        jvmTest.dependencies {
            implementation(kotlin("test"))
            implementation(project(":cpu:6502"))
        }
    }
}
