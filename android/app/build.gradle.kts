plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "br.com.jarvis.assistant"
    compileSdk = 36

    defaultConfig {
        applicationId = "br.com.jarvis.assistant"
        minSdk = 26
        targetSdk = 36
        versionCode = 27
        versionName = "0.7.6"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Endereço público do arquivo de versão (versao.json). Vem do pipeline de release;
        // vazio = atualização automática desligada nesta compilação.
        val updateUrl = (System.getenv("JARVIS_UPDATE_URL") ?: "").trim()
        require(updateUrl.isEmpty() || updateUrl.startsWith("https://")) { "JARVIS_UPDATE_URL precisa começar com https://" }
        buildConfigField("String", "UPDATE_MANIFEST_URL", "\"$updateUrl\"")
    }

    // Assinatura fixa de release: o arquivo e as senhas vêm só dos segredos do GitHub Actions.
    // Sem eles (compilação local ou de testes), o APK de release não é assinado.
    val releaseKeystore = System.getenv("JARVIS_KEYSTORE_PATH")?.let { file(it) }?.takeIf { it.exists() }
    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = releaseKeystore
                storePassword = System.getenv("JARVIS_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("JARVIS_KEY_ALIAS") ?: "jarvis"
                keyPassword = System.getenv("JARVIS_KEY_PASSWORD") ?: System.getenv("JARVIS_KEYSTORE_PASSWORD")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            if (releaseKeystore != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        animationsDisabled = true
    }
    // Tela do tablet: usa os mesmos arquivos de desenho do JARVIS do computador (desktop/agent/ui).
    sourceSets.getByName("main").assets.srcDir(layout.buildDirectory.dir("generated/hud-assets").get().asFile)
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { jvmToolchain(17) }

val copiarVisualDoComputador = tasks.register<Sync>("copiarVisualDoComputador") {
    from(rootProject.file("../desktop/agent/ui")) {
        include("css/**", "fonts/**", "js/reactor.js", "js/telemetry.js", "js/modules.js", "js/brain.js")
    }
    into(layout.buildDirectory.dir("generated/hud-assets/hud/ui"))
}
tasks.named("preBuild") { dependsOn(copiarVisualDoComputador) }

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.10.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.camera:camera-camera2:1.5.2")
    implementation("androidx.camera:camera-lifecycle:1.5.2")
    implementation("androidx.camera:camera-view:1.5.2")
    implementation("com.google.android.gms:play-services-location:21.3.0")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
    implementation("androidx.work:work-runtime-ktx:2.10.3")
    implementation("androidx.webkit:webkit:1.14.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")
    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    // O org.json do Android só existe no aparelho; nos testes no computador usamos a biblioteca original.
    testImplementation("org.json:json:20250517")

    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test:rules:1.7.0")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
