// Loki Kit: what every Craft front end of this kind shares. Nothing here knows which engine it
// talks to: an app hands it a CommandProfile (its tabs, its named command sets) and a transport.
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.androidLibrary)
}

// The coordinates another Craft app depends on (`com.appthere.loki:kit`), by composite build or once published.
group = "com.appthere.loki"
version = "0.1.0"

kotlin {
    // Declared before the targets and the javaMain edges below, which would otherwise switch the default hierarchy off
    // and leave iosMain out of the iOS compilations.
    applyDefaultHierarchyTemplate()
    // A warning fails the build, so the build stays without any (#229). Not on iOS yet: nothing compiles it in CI (#228).
    jvm { compilerOptions { allWarningsAsErrors.set(true) } }
    androidTarget { compilerOptions { allWarningsAsErrors.set(true) } }
    // LocalFile, ByteInput and ByteOutput are Java's own classes on the JVM and the kit's on iOS (LocalFiles.kt), which
    // takes expect and actual classes. Kotlin still calls them Beta and asks for this option to use them.
    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") }
    // The engine's C ABI, bound once for every app (src/nativeInterop/cinterop/lokiAbi.def, CinteropSession.kt). The
    // app's framework links the engine library.
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.compilations.getByName("main").cinterops.create("lokiAbi") {
            definitionFile.set(file("src/nativeInterop/cinterop/lokiAbi.def"))
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.ui)
            implementation(libs.coroutines.core)
            api(libs.serialization.json)
            implementation(libs.lucide)
            implementation(compose.components.resources)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        // Shared by the desktop and Android: the engine's binding through JNA (JnaSession.kt) and the kept settings'
        // files (FileSettingsStore.kt).
        val javaMain by creating { dependsOn(commonMain.get()) }
        jvmMain { dependsOn(javaMain) }
        androidMain { dependsOn(javaMain) }
        jvmMain.dependencies {
            // The off-screen screenshot runner draws with the desktop's Skia.
            implementation(compose.desktop.currentOs)
            implementation(libs.jna)
            implementation(libs.pdfbox)
        }
        androidMain.dependencies {
            // Ink drawn straight to the display's front buffer while a pen moves (InkLayer.android.kt).
            implementation(libs.graphics.core)
            // The document pickers' activity results (UsersFiles.android.kt).
            implementation(libs.androidx.activity.compose)
            implementation("${libs.jna.android.get()}@aar")
        }
    }
}

android {
    namespace = "com.appthere.loki.kit"
    compileSdk = 36
    defaultConfig { minSdk = 26 }
    // Android Lint runs in scripts/check.sh (#230). The baseline holds the findings it had when it was added, to be
    // worked down; any new one, warnings included, fails the check. Dependency-version checks are off: they ask the
    // network what is newest, so their findings change from day to day without any change here.
    lint {
        baseline = file("lint-baseline.xml")
        warningsAsErrors = true
        disable += setOf("AndroidGradlePluginVersion", "GradleDependency", "NewerVersionAvailable")
    }
}

// The interface font (composeResources/font) every Craft front end shares.
compose.resources {
    packageOfResClass = "com.appthere.loki.kit.res"
    generateResClass = always
}

tasks.withType<Test>().configureEach {
    // A failure names its test and says why on the console, so no one has to read the XML reports for it.
    // Under -q (quiet) as well.
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        quiet {
            events("failed")
            exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        }
    }
}
