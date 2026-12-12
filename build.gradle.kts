plugins {
    alias(libs.plugins.kotlinMultiplatform)
}

group = "org.napharcos"
version = "1.0-SNAPSHOT"

repositories {
    mavenCentral()
}

kotlin {
    mingwX64("native").apply {
        compilations.getByName("main") {

            cinterops {
                val sqlite by creating {
                    definitionFile.set(project.file("src/nativeInterop/cinterop/sqlite.def"))
                    packageName("sqlite")
                    compilerOpts("-Isrc/nativeInterop/cinterop")
                    includeDirs.allHeaders("src/nativeInterop/cinterop")
                }
                val kernel by creating {
                    definitionFile.set(project.file("src/nativeInterop/cinterop/kernel.def"))
                    packageName("kernel")
                    compilerOpts("-Isrc/nativeInterop/cinterop")
                    includeDirs.allHeaders("src/nativeInterop/cinterop")
                }
                val kofi by creating {
                    definitionFile.set(project.file("src/nativeInterop/cinterop/kofi_webview.def"))
                    packageName("kofi")
                    compilerOpts("-Isrc/nativeInterop/cinterop")
                    includeDirs.allHeaders("src/nativeInterop/cinterop")
                }
            }
        }

        binaries {
            executable {
                entryPoint = "main"
                linkerOpts(
                    "-static-libgcc",
                    "-static-libstdc++",
                    "-Wl,-Bstatic",
                    "-lwinpthread",
                    "-Wl,-Bdynamic",
                    "-Wl,-subsystem,windows",
                    "src/nativeMain/resources/resource.res"
                )
            }
        }
    }

    sourceSets {
        nativeMain.dependencies {
            implementation(libs.kotlinx.coroutines)
        }
    }
}

tasks.named("linkDebugExecutableNative") {
    finalizedBy(regManifest)
}

tasks.named("linkReleaseExecutableNative") {
    finalizedBy(regReleaseManifest)
}

interface InjectedExecOps {
    @get:Inject
    val execOps: ExecOperations
}

val regManifest by tasks.registering {
    val injected = project.objects.newInstance<InjectedExecOps>()

    doLast {
        val manifestFile = file("src/nativeMain/resources/app.manifest")
        val exeFile = file("build/bin/native/debugExecutable/Androws_COD_Mobile_Keymap.exe")
        val mt = "C:\\Program Files (x86)\\Windows Kits\\10\\bin\\10.0.28000.0\\x64\\mt.exe"

        injected.execOps.exec {
            commandLine(mt, "-manifest", manifestFile.absolutePath, "-outputresource:${exeFile.absolutePath};#1")
        }
    }
}

val regReleaseManifest by tasks.registering {
    val injected = project.objects.newInstance<InjectedExecOps>()

    doLast {
        val manifestFile = file("src/nativeMain/resources/app.manifest")
        val exeFile = file("build/bin/native/releaseExecutable/Androws_COD_Mobile_Keymap.exe")
        val mt = "C:\\Program Files (x86)\\Windows Kits\\10\\bin\\10.0.28000.0\\x64\\mt.exe"

        injected.execOps.exec {
            commandLine(mt, "-manifest", manifestFile.absolutePath, "-outputresource:${exeFile.absolutePath};#1" )
        }
    }
}