// SPDX-FileCopyrightText: 2026 The Elkslop contributors
// SPDX-FileCopyrightText: 2026 The Beebslop contributors
// SPDX-License-Identifier: BSD-3-Clause

plugins {
    kotlin("multiplatform") version "2.4.21" apply false
}

// The emulators ask for these modules as slop:cpu and so on, and Gradle builds
// them from here, because each emulator's settings include this build.
subprojects { group = "slop" }
