// SPDX-License-Identifier: BSD-3-Clause

plugins {
    id("slop.kotlin")
}

// The desktop front end is JVM-only (Swing). It is only the window: :host runs the
// machine, and all emulation lives in the platform-independent :spectrum and slop:z80.
kotlin {
    jvm()

    sourceSets {
        jvmMain.dependencies {
            implementation(project(":host"))
        }
        jvmTest.dependencies { implementation(kotlin("test")) }
    }
}

// The tests draw images but open no windows; headless AWT needs no display.
tasks.withType<Test>().configureEach {
    systemProperty("java.awt.headless", "true")
    testLogging { events("passed", "skipped", "failed") }
}

val mainCompilation = kotlin.jvm().compilations.getByName("main")
val mainClassName = "spectrum.desktop.MainKt"

tasks.register<JavaExec>("run") {
    group = "application"
    description = "Open the emulator window. Pass options with --args=\"...\"."
    mainClass.set(mainClassName)
    classpath(mainCompilation.output.allOutputs)
    mainCompilation.runtimeDependencyFiles?.let { classpath(it) }
    workingDir = rootProject.projectDir
    jvmArgs("-Dapple.awt.application.name=ZX Spectrum")
}

tasks.register<Jar>("fatJar") {
    group = "distribution"
    description = "Build a self-contained runnable jar in desktop/build/libs."
    archiveBaseName.set("zx-spectrum")
    manifest { attributes("Main-Class" to mainClassName) }
    from(mainCompilation.output.allOutputs)
    from(rootProject.files("LICENSE", "NOTICE")) { into("META-INF/zx-spectrum") }
    from(rootProject.files("LICENSES/LicenseRef-Amstrad.txt")) { into("META-INF/zx-spectrum/LICENSES") }
    from({ mainCompilation.runtimeDependencyFiles?.filter { it.name.endsWith(".jar") }?.map { zipTree(it) } })
    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/versions/**/module-info.class")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}
