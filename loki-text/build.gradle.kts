plugins {
    alias(libs.plugins.kotlinMultiplatform) apply false
    alias(libs.plugins.composeMultiplatform) apply false
    alias(libs.plugins.composeCompiler) apply false
    alias(libs.plugins.androidApplication) apply false
    alias(libs.plugins.androidLibrary) apply false
    alias(libs.plugins.kotlinSerialization) apply false
    alias(libs.plugins.detekt)
}

// detekt, Kotlin static analysis, over the kit's and the app's main sources (not their tests): scripts/check.sh runs
// it (#230). config/detekt.yml says where this project departs from detekt's defaults.
detekt {
    source.setFrom(listOf("kit", "app").flatMap { module ->
        // The kotlin folders alone: the build writes into the app's commonMain (its translations).
        file("$module/src").listFiles().orEmpty().filter { it.name.endsWith("Main") }.map { it.resolve("kotlin") }
    })
    config.setFrom(file("config/detekt.yml"))
    buildUponDefaultConfig = true
    parallel = true
    baseline = file("detekt-baseline.xml")
}
