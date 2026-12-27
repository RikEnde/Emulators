// SPDX-License-Identifier: BSD-3-Clause

plugins {
    id("slop.kotlin")
}

// What every CPU needs whatever its family. It depends on nothing.
kotlin {
    jvm()
    macosArm64()
    macosX64()
    linuxArm64()
    linuxX64()
    mingwX64()

    sourceSets {
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}
