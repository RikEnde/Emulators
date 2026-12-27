// SPDX-License-Identifier: BSD-3-Clause

// What every module has in common; each applies this as id("slop.kotlin").

import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("multiplatform")
}

kotlin {
    jvm {
        // Java 17 bytecode and API, whichever JDK runs the build, so the jars run on 17+.
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
            freeCompilerArgs.add("-Xjdk-release=17")
        }
    }
}
