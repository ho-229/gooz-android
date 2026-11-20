plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val mapsRepo = rootProject.file(providers.gradleProperty("goozMapsDir").getOrElse("../gooz-maps"))
val mapOutput = layout.buildDirectory.dir("generated/goozMaps")
val generateMaps by tasks.registering(Exec::class) {
    val packer = mapsRepo.resolve("tools/package_maps.py")
    val python = providers.gradleProperty("goozPython").getOrElse(
        if (System.getProperty("os.name").startsWith("Windows")) "python" else "python3"
    )
    inputs.files(fileTree(mapsRepo) {
        include("tools/package_maps.py", "tools/package_layout.py", "packages/**", "common/*.json",
            "examples/ink-fair/*.json", "reference/c107-*.json")
        exclude("packages/*/manifest.json", "packages/*/extraction-report.json")
    }).withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.dir(mapOutput)
    commandLine(python, "-B", packer, "--android-output", mapOutput.get().asFile)
    doFirst {
        check(packer.isFile && mapsRepo.resolve("assets/maps/outdoor/bigsight.pmtiles").isFile) {
            "Missing gooz-maps checkout at $mapsRepo. Place it beside gooz or set -PgoozMapsDir=/path/to/gooz-maps."
        }
        // Drop outputs of editions removed since the previous build.
        val generated = mapOutput.get().asFile
        check(!generated.exists() || generated.deleteRecursively()) { "Cannot clear generated maps at $generated" }
    }
}

tasks.named("preBuild") { dependsOn(generateMaps) }
tasks.withType<Test>().configureEach {
    dependsOn(generateMaps)
    inputs.dir(mapOutput).withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("gooz.testMaps", mapOutput.get().asFile.absolutePath)
}

android {
    namespace = "app.gooz.android"
    compileSdk { version = release(37) }

    sourceSets {
        getByName("main").assets.directories.addAll(listOf(
            mapsRepo.resolve("assets").absolutePath, mapOutput.get().dir("assets").asFile.absolutePath
        ))
        getByName("androidTest").assets.directories.add(mapOutput.get().dir("androidTestAssets").asFile.absolutePath)
    }

    defaultConfig {
        applicationId = "app.gooz.android"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
        buildConfigField("boolean", "MOCK_NAVIGATION", "false")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        testInstrumentationRunnerArguments["additionalTestOutputDir"] = "/sdcard/Android/media/app.gooz.android/additional_test_output"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    buildTypes {
        debug { buildConfigField("boolean", "MOCK_NAVIGATION", "true") }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // Real-device UX testing needs optimized Compose code while retaining mock navigation.
        create("preview") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
            buildConfigField("boolean", "MOCK_NAVIGATION", "true")
        }
    }
}

dependencies {
    implementation(libs.httpcore)
    implementation(libs.okhttp)
    implementation(libs.re2j)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.browser)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.appcompat)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.tooling.preview)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.androidx.lifecycle.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.maplibre.native)
    implementation(libs.coil.compose)
    implementation(libs.coil.network)
    debugImplementation(libs.androidx.compose.tooling)
    debugImplementation(libs.androidx.compose.test.manifest)
    testImplementation(libs.junit)
    testImplementation(libs.json)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.test)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.espresso)
    androidTestImplementation(libs.androidx.test.intents)
}
