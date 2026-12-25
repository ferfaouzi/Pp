plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.roborazzi)
}

// La signature Release n'est active que si ces variables sont fournies (CI ou poste local).
val releaseKeystore: String? = System.getenv("TUNISOUM_KEYSTORE")

android {
    namespace = "tn.tunisoum.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "tn.tunisoum.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "1.1.0"
        // Adresse HTTPS du serveur. Vide : l'application fonctionne sans serveur et les envois restent « en attente ».
        buildConfigField("String", "API_BASE_URL", "\"${System.getenv("TUNISOUM_API_URL") ?: ""}\"")
        // Chaque parcours repart d'une application vide.
        testInstrumentationRunnerArguments["clearPackageData"] = "true"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    androidResources {
        localeFilters += listOf("fr", "ar", "en")
    }
    signingConfigs {
        if (releaseKeystore != null) create("release") {
            storeFile = file(releaseKeystore)
            storePassword = System.getenv("TUNISOUM_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("TUNISOUM_KEY_ALIAS")
            keyPassword = System.getenv("TUNISOUM_KEY_PASSWORD")
        }
    }
    buildTypes {
        debug { applicationIdSuffix = ".debug"; versionNameSuffix = "-debug" }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildFeatures { compose = true; buildConfig = true }
    testOptions { execution = "ANDROIDX_TEST_ORCHESTRATOR"; unitTests { isIncludeAndroidResources = true; all { it.maxHeapSize = "3g" } } }
    // Les mêmes tests tournent sur Robolectric et sur un appareil ou un émulateur.
    sourceSets { listOf("test", "androidTest").forEach { getByName(it).java.srcDir("src/sharedTest/java") } }
    lint { abortOnError = true; checkDependencies = true; disable += listOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi") }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    // Les schémas servent au test de migration.
    sourceSets { getByName("test").resources.srcDir("schemas") }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17); freeCompilerArgs.add("-Xannotation-default-target=param-property") } }
ksp { arg("room.schemaLocation", "$projectDir/schemas") }

dependencies {
    implementation(project(":domain"))
    implementation(libs.core.ktx); implementation(libs.core.splash); implementation(libs.appcompat)
    implementation(libs.activity.compose); implementation(libs.lifecycle.runtime.compose); implementation(libs.lifecycle.viewmodel.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui); implementation(libs.compose.foundation); implementation(libs.compose.material3)
    implementation(libs.compose.icons); implementation(libs.compose.tooling.preview); debugImplementation(libs.compose.tooling)
    implementation(libs.navigation.compose)
    implementation(libs.hilt.android); ksp(libs.hilt.compiler)
    implementation(libs.hilt.viewmodel.compose); implementation(libs.hilt.work); ksp(libs.hilt.ext.compiler)
    implementation(libs.room.runtime); implementation(libs.room.ktx); ksp(libs.room.compiler)
    implementation(libs.work.runtime); implementation(libs.datastore); implementation(libs.exif)
    implementation(libs.coil.compose); implementation(libs.coil.network); implementation(libs.retrofit); implementation(libs.retrofit.serialization)
    implementation(libs.serialization.json); implementation(libs.coroutines.android); implementation(libs.reorderable)

    testImplementation(libs.junit); testImplementation(libs.robolectric); testImplementation(libs.coroutines.test)
    testImplementation(libs.androidx.test.core); testImplementation(libs.androidx.test.junit); testImplementation(libs.work.testing)
    testImplementation(platform(libs.compose.bom)); testImplementation(libs.compose.test.junit4); debugImplementation(libs.compose.test.manifest)
    androidTestImplementation(libs.junit); androidTestImplementation(libs.androidx.test.core); androidTestImplementation(libs.androidx.test.junit); androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(platform(libs.compose.bom)); androidTestImplementation(libs.compose.test.junit4); androidTestImplementation(libs.work.testing); androidTestImplementation(libs.okhttp.mockwebserver)
    androidTestUtil(libs.androidx.test.orchestrator)
    // Le vrai serveur tourne pendant les tests de bout en bout (EndToEndTest).
    testImplementation(project(":server")); testImplementation(libs.ktor.server.core)
    testImplementation(libs.roborazzi); testImplementation(libs.roborazzi.compose); testImplementation(libs.okhttp.mockwebserver)
}
