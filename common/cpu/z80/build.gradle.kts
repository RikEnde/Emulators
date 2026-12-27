// SPDX-License-Identifier: BSD-3-Clause

plugins {
    id("slop.kotlin")
}

kotlin {
    jvm()
    macosArm64()
    macosX64()
    linuxArm64()
    linuxX64()
    mingwX64()

    sourceSets {
        commonMain.dependencies { api(project(":cpu:core")) }
        commonTest.dependencies { implementation(kotlin("test")) }
        jvmTest.dependencies { implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0") }
    }
}

// Frank Cringle's exercisers, which take about a minute each: ../gradlew -q :cpu:z80:zexdoc
for ((name, what) in mapOf(
    "zexdoc" to "the documented flags",
    "zexall" to "all flags, documented or not",
)) {
    tasks.register<JavaExec>(name) {
        group = "verification"
        description = "Compare every group of Z80 instructions with a real Z80, looking at $what."
        val tests = kotlin.jvm().compilations["test"]
        classpath(tests.output.allOutputs, tests.runtimeDependencyFiles)
        mainClass = "slop.cpu.ZexKt"
        args(name)
    }
}
