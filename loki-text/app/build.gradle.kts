import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.androidApplication)
}

kotlin {
    // The default source-set hierarchy (iosMain shared by the two iOS targets).
    applyDefaultHierarchyTemplate()
    // A warning fails the build, so the build stays without any (#229). Not on iOS yet: nothing compiles it in CI (#228).
    jvm { compilerOptions { allWarningsAsErrors.set(true) } }
    androidTarget { compilerOptions { allWarningsAsErrors.set(true) } }

    // The Rust engine is linked as a static library into the iOS framework, which the kit's binding calls.
    // `cargo xtask`-style build scripts in ../scripts produce target/<triple>/release/libloki_ffi.a first.
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        val triple = if (target.name == "iosArm64") "aarch64-apple-ios" else "aarch64-apple-ios-sim"
        target.binaries.framework {
            baseName = "LokiApp"
            isStatic = true
            linkerOpts("-L${rootDir}/target/$triple/release", "-lloki_ffi")
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(project(":kit"))
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.ui)
            implementation(compose.components.resources)
            implementation(libs.coroutines.core)
            implementation(libs.serialization.json)
            implementation(libs.lucide)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        jvmTest.dependencies {
            // Drives the real app in tests (LongDocumentTest).
            @OptIn(org.jetbrains.compose.ExperimentalComposeLibrary::class)
            implementation(compose.uiTest)
        }
        jvmMain {
            dependencies {
                implementation(compose.desktop.currentOs)
                implementation(libs.jna)
                implementation(libs.coroutines.swing)
                // JetBrains Runtime API: a custom title bar when the JVM is a JBR (already on the classpath through Compose).
                implementation(libs.jbr.api)
            }
        }
        androidMain {
            dependencies {
                implementation(libs.androidx.activity.compose)
                implementation("${libs.jna.get()}@aar")
            }
        }
    }
}

// Google Play's upload key (docs/android-release.md says how to make one and where it goes). Set, the release build is
// signed with it; unset, with the debug key, so a release build still installs for local performance tests, though Play
// refuses it. LOKI_REQUIRE_UPLOAD_KEY=1 makes a missing key an error, for builds meant for Play.
fun env(name: String): String? = providers.environmentVariable(name).orNull?.takeIf { it.isNotBlank() }
val uploadKeystore = env("LOKI_UPLOAD_KEYSTORE")
if (uploadKeystore == null && env("LOKI_REQUIRE_UPLOAD_KEY") == "1") {
    throw GradleException("LOKI_REQUIRE_UPLOAD_KEY=1 but LOKI_UPLOAD_KEYSTORE is not set: this build would be signed with the debug key")
}

android {
    namespace = "com.appthere.loki.text"
    // Android Lint runs in scripts/check.sh (#230). The baseline holds the one finding left, RestrictedApi on
    // MainActivity.dispatchKeyEvent (see there); any other, warnings included, fails the check. Dependency-version
    // checks are off: they ask the network what is newest, so their findings change from day to day without any change
    // here.
    lint {
        baseline = file("lint-baseline.xml")
        warningsAsErrors = true
        disable += setOf("AndroidGradlePluginVersion", "GradleDependency", "NewerVersionAvailable")
    }
    compileSdk = 36
    defaultConfig {
        applicationId = "com.appthere.loki.text"
        minSdk = 26
        // Google Play takes new apps and updates only when they target Android 16 (API 36) or later, since Aug 31 2026.
        targetSdk = 36
        // Play takes each version code once, each higher than the last: builds for Play set it (CI uses its run number).
        versionCode = env("LOKI_VERSION_CODE")?.let { code ->
            code.toIntOrNull()?.takeIf { it > 0 } ?: throw GradleException("LOKI_VERSION_CODE must be a positive whole number, not '$code'")
        } ?: 1
        versionName = "0.1.0"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }
    // libloki_ffi.so per ABI, built by scripts/build-android.sh into src/androidMain/jniLibs.
    sourceSets["main"].jniLibs.srcDir("src/androidMain/jniLibs")

    signingConfigs {
        uploadKeystore?.let { keystore ->
            create("upload") {
                fun required(name: String) = env(name) ?: throw GradleException("LOKI_UPLOAD_KEYSTORE is set, so $name must be too")
                storeFile = file(keystore)
                storePassword = required("LOKI_UPLOAD_KEYSTORE_PASSWORD")
                keyAlias = required("LOKI_UPLOAD_KEY_ALIAS")
                keyPassword = required("LOKI_UPLOAD_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // Not debuggable, so Compose and ART optimise fully. R8 stays off until JNA's reflection has keep rules.
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("upload") ?: signingConfigs.getByName("debug")
        }
    }
}

compose.resources {
    packageOfResClass = "com.appthere.loki.text.res"
}

// Interface translations live in storytold/craft-i18n (the commit in ../../craft-i18n.rev), as the desktop front end's
// do: its locales/<code>/common.tsv and wordcraft.tsv are copied in at build time from CRAFT_I18N_DIR, with an index of
// the languages. Without CRAFT_I18N_DIR the app is English only. The copies are build output, not part of this repository.
val i18nOut = layout.projectDirectory.dir("src/commonMain/composeResources/files/i18n")
val copyI18n by tasks.registering {
    val src = providers.environmentVariable("CRAFT_I18N_DIR").orNull?.let { file("$it/locales") }
    inputs.property("source", src?.path ?: "")
    outputs.dir(i18nOut)
    // With no catalogs to read, run every time so that every build shows the warning below.
    outputs.upToDateWhen { src?.isDirectory == true }
    doLast {
        val out = i18nOut.asFile
        // Start empty: catalogs left from an earlier build would still be packaged.
        out.deleteRecursively()
        out.mkdirs()
        val codes = mutableListOf<String>()
        src?.listFiles()?.filter { it.isDirectory }?.sortedBy { it.name }?.forEach { dir ->
            val files = listOf("common.tsv", "wordcraft.tsv").map { File(dir, it) }.filter { it.isFile }
            if (files.isEmpty()) return@forEach
            val to = File(out, dir.name).apply { mkdirs() }
            files.forEach { it.copyTo(File(to, it.name), overwrite = true) }
            codes += dir.name
        }
        File(out, "locales.txt").writeText(codes.joinToString("\n"))
        if (codes.isEmpty()) {
            val reason = if (src == null) "CRAFT_I18N_DIR is not set" else "no catalogs found in $src"
            logger.warn("WARNING: this build is English only: $reason.")
        }
    }
}
// Every task that reads the shared resources (Compose's copies and its resource accessors) waits for the catalogs.
tasks.matching { it.name != "copyI18n" && (it.name.contains("ComposeResources") || it.name.contains("ValueResources") || it.name.contains("ResourceAccessors")) }
    .configureEach { dependsOn(copyI18n) }
// Compose's copy into the Android assets keeps files its source no longer has, such as removed catalogs: start it empty.
tasks.matching { it.name.startsWith("copy") && it.name.endsWith("ComposeResourcesToAndroidAssets") }
    .configureEach {
        val copied = outputs.files
        doFirst { copied.forEach { it.deleteRecursively() } }
    }

compose.desktop {
    application {
        mainClass = "com.appthere.loki.text.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "Loki Text"
            packageVersion = "1.0.0"
            // The installer and launcher icon (the Loki Text icon, from icons/).
            linux { iconFile.set(project.file("icons/loki-text.png")) }
            windows { iconFile.set(project.file("icons/loki-text.ico")) }
            macOS { iconFile.set(project.file("icons/loki-text.icns")) }
        }
        // The desktop run finds libloki_ffi next to the working dir or via -Dloki.lib.
        jvmArgs += "-Dloki.lib=${rootDir}/target/release"
        // On a Mac the Dock and the application menu show this name instead of the main class (MainKt).
        // `-Xdock` is a Mac-only JVM option: other systems refuse to start with it.
        if (System.getProperty("os.name").orEmpty().startsWith("Mac")) jvmArgs += "-Xdock:name=Loki Text"
    }
}

// Tests that drive the real engine load target/release/libloki_ffi, so it is rebuilt first: a library older than the
// engine fails tests with "unknown command" for commands added since. Cargo does nothing when it is up to date.
val buildEngine by tasks.registering(Exec::class) {
    workingDir = rootDir
    commandLine("cargo", "build", "--release", "-p", "loki-ffi")
}
tasks.withType<Test>().configureEach {
    dependsOn(buildEngine)
    systemProperty("loki.lib", "${rootDir}/target/release")
    // Tests that drive the whole app keep settings, recent documents and recovery files out of the developer's own profile.
    val testHome = layout.buildDirectory.dir("test-home/$name").get().asFile
    systemProperty("user.home", testHome.path)
    environment("XDG_CONFIG_HOME", testHome.resolve(".config").path)
    environment("APPDATA", testHome.resolve("AppData").path)
    doFirst { testHome.deleteRecursively() }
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
