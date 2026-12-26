// SPDX-FileCopyrightText: 2026 The Elkslop contributors
// SPDX-FileCopyrightText: 2026 The Beebslop contributors
// SPDX-FileCopyrightText: 2026 The C64slop contributors
// SPDX-FileCopyrightText: 2026 The AppleIIslop contributors
// SPDX-License-Identifier: BSD-3-Clause

// Opens everything as one project in an IDE. Each folder is also a build of its own.
rootProject.name = "emulators"
includeBuild("common")
includeBuild("acorn-electron")
includeBuild("bbc-micro")
includeBuild("commodore-64")
includeBuild("appleII")
