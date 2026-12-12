import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    id("com.nexustools.knode.jest")
}

kotlin {
    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }
    }

    mingwX64 {
        binaries.all {
            linkerOpts(
                "-lole32",
                "-lcomdlg32",
                "-lgdi32",
                "-luser32",
                "-lws2_32",
                "-lsecur32",
                "-lcrypt32",
                "-lwinhttp",
                "-lshell32",
                "-luuid",
                "-lwindowscodecs",
                "-liphlpapi",
                "-lcomctl32",
                "-luxtheme",
                "-ldwmapi",
                "-lmsimg32"
            )
        }
    }

    macosArm64()

    listOf(linuxX64(), linuxArm64()).forEach { target ->
        target.compilations.getByName("main").cinterops.create("kdeAbi") {
            defFile(project.file("src/nativeInterop/cinterop/kde_abi.def"))
        }
    }

    sourceSets {
        val commonMain by getting {
            dependencies {
                api(project(":system"))
                api("com.nexustools.knode:desktop:0.1.0-SNAPSHOT")
                implementation(libs.kotlinx.coroutines.core)
            }
        }

        val jvmMain by getting {
            dependsOn(commonMain)
            dependencies {
                api(project(":jvm"))
                implementation(libs.kotlinx.coroutinesSwing)
                implementation(libs.sqlite.jdbc)
            }
        }

        val nativeDesktopMain by creating {
            dependsOn(commonMain)
        }

        val mingwMain by creating {
            dependsOn(nativeDesktopMain)
        }

        val mingwX64Main by getting {
            dependsOn(mingwMain)
        }

        val macosMain by creating {
            dependsOn(nativeDesktopMain)
            dependencies {
                api(project(":apple"))
            }
        }

        val macosArm64Main by getting {
            dependsOn(macosMain)
        }

        val linuxMain by creating {
            dependsOn(nativeDesktopMain)
        }

        val linuxX64Main by getting {
            dependsOn(linuxMain)
        }

        val linuxArm64Main by getting {
            dependsOn(linuxMain)
        }

        val commonJest = maybeCreate("commonJest").apply {
            dependencies {
                implementation("com.nexustools.knode.jest:core:0.1.0-SNAPSHOT")
            }
        }

        val jvmJest = maybeCreate("jvmJest").apply {
            dependsOn(commonJest)
        }

        val nativeDesktopJest = maybeCreate("nativeDesktopJest").apply {
            dependsOn(commonJest)
        }

        val mingwJest = maybeCreate("mingwJest").apply {
            dependsOn(nativeDesktopJest)
        }

        val mingwX64Jest = maybeCreate("mingwX64Jest").apply {
            dependsOn(mingwJest)
        }

        val macosJest = maybeCreate("macosJest").apply {
            dependsOn(nativeDesktopJest)
        }

        val macosArm64Jest = maybeCreate("macosArm64Jest").apply {
            dependsOn(macosJest)
        }

        val linuxJest = maybeCreate("linuxJest").apply {
            dependsOn(nativeDesktopJest)
        }

        val linuxX64Jest = maybeCreate("linuxX64Jest").apply {
            dependsOn(linuxJest)
        }

        val linuxArm64Jest = maybeCreate("linuxArm64Jest").apply {
            dependsOn(linuxJest)
        }
    }
}
