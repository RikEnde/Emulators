// SPDX-License-Identifier: BSD-3-Clause

// Opens everything as one project in an IDE. Each folder is also a build of its own.
rootProject.name = "emulators"
includeBuild("common")
includeBuild("acorn-electron")
includeBuild("acorn-archimedes")
includeBuild("bbc-micro")
includeBuild("commodore-64")
includeBuild("appleII")
includeBuild("zx-spectrum")
