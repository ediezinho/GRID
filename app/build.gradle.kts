import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// A chave de assinatura fica fora do repositório: em keystore.properties (local) ou em segredos do CI.
val keys = Properties().apply { rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use(::load) }
fun key(name: String): String? = keys.getProperty(name) ?: System.getenv("GRID_" + name.uppercase())

val versionText = "0.1.10"

android {
    namespace = "app.grid"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.grid.drive"
        minSdk = 24
        targetSdk = 36
        versionName = versionText
        versionCode = versionText.split('.').map(String::toInt).let { (a, b, c) -> a * 10000 + b * 100 + c }
        buildConfigField("String", "SITE", "\"https://pitdash.app\"")
        buildConfigField("String", "UPDATE_REPO", "\"${providers.gradleProperty("grid.updateRepo").getOrElse("")}\"")
    }

    signingConfigs {
        if (key("storeFile") != null) create("release") {
            storeFile = rootProject.file(key("storeFile")!!)
            storePassword = key("storePassword")
            keyAlias = key("keyAlias")
            keyPassword = key("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
        debug { applicationIdSuffix = ".debug" }
    }

    flavorDimensions += "loja"
    productFlavors {
        /** APK para instalar à mão, com atualização pelo GitHub. */
        create("sideload") { dimension = "loja" }
        /** Pacote do Google Play. É o que o Android Auto aceita num carro de verdade. */
        create("play") { dimension = "loja" }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    testOptions { unitTests { isIncludeAndroidResources = true; all { it.maxHeapSize = "2g"; it.maxParallelForks = 1; it.setForkEvery(0); for (k in listOf("grid.shots", "grid.video", "grid.site", "grid.server")) System.getProperty(k)?.let { d -> it.systemProperty(k, d) }; it.testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL } } } }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    lint { disable += setOf("MissingTranslation"); abortOnError = true }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(project(":core"))
    implementation(platform("androidx.compose:compose-bom:2026.02.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.savedstate:savedstate-ktx:1.4.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    // Só para montar o vídeo compartilhado: corta, enquadra e aplica a arte por cima.
    implementation("androidx.media3:media3-transformer:1.11.2")
    implementation("androidx.media3:media3-effect:1.11.2")
    implementation("androidx.exifinterface:exifinterface:1.4.1")
    // Entrar com o Google. O resto da conta fala direto com o nosso servidor.
    implementation("androidx.credentials:credentials:1.6.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.6.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.2.0")
    implementation("androidx.car.app:app:1.7.0")
    implementation("androidx.car.app:app-projected:1.7.0")

    testImplementation(kotlin("test-junit"))
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("androidx.car.app:app-testing:1.7.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
