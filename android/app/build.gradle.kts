import java.net.URI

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
        versionCode = 44
        versionName = "0.9.3"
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
            // Celulares e tablets usam processador ARM: o APK publicado leva só ARM (64 e 32 bits).
            // Sem isso o APK passa de 150 MB (o GitHub não aceita arquivo acima de 100 MB).
            // Os testes no emulador usam a versão de testes (debug), que continua com x86.
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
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
    // Modelo de reconhecimento da câmera do GPS (baixado na compilação, não fica no repositório).
    sourceSets.getByName("main").assets.srcDir(layout.buildDirectory.dir("generated/modelos").get().asFile)
    androidResources { noCompress += "tflite" }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { jvmToolchain(17) }

val copiarVisualDoComputador = tasks.register<Sync>("copiarVisualDoComputador") {
    from(rootProject.file("../desktop/agent/ui")) {
        include("css/**", "fonts/**", "js/reactor.js", "js/telemetry.js", "js/modules.js", "js/brain.js", "falas/**")
    }
    into(layout.buildDirectory.dir("generated/hud-assets/hud/ui"))
}
// Modelo EfficientDet-Lite2 (COCO: pessoas, animais, ciclistas, motos, veículos, semáforos, placa de PARE),
// publicado pelo Google para o MediaPipe. Licença Apache 2.0. O Lite2 enxerga em 448 px (o Lite0 em 320 px):
// reconhece de mais longe e erra menos, à custa de um pouco mais de processamento.
val baixarModeloVisao = tasks.register("baixarModeloVisao") {
    val destino = layout.buildDirectory.file("generated/modelos/visao/efficientdet_lite2.tflite")
    outputs.file(destino)
    doLast {
        val arquivo = destino.get().asFile
        if (arquivo.exists() && arquivo.length() > 1_000_000) return@doLast
        arquivo.parentFile.mkdirs()
        val enderecos = listOf(
            "https://storage.googleapis.com/mediapipe-models/object_detector/efficientdet_lite2/int8/latest/efficientdet_lite2.tflite",
            "https://storage.googleapis.com/mediapipe-models/object_detector/efficientdet_lite2/int8/1/efficientdet_lite2.tflite",
            "https://huggingface.co/litert-community/MediaPipe-ObjectDetector-EfficientDet-Lite2/resolve/main/efficientdet_lite2_int8.tflite"
        )
        var ultimoErro: Exception? = null
        for (url in enderecos) {
            try {
                URI(url).toURL().openStream().use { entrada -> arquivo.outputStream().use { entrada.copyTo(it) } }
                if (arquivo.length() > 1_000_000) { println("Modelo da câmera baixado: $url (${arquivo.length()} bytes)"); return@doLast }
            } catch (e: Exception) { ultimoErro = e }
        }
        arquivo.delete()
        throw GradleException("Não consegui baixar o modelo da câmera do GPS", ultimoErro)
    }
}
tasks.named("preBuild") { dependsOn(copiarVisualDoComputador, baixarModeloVisao) }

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
    // GPS: mapa de navegação gratuito (MapLibre) e reconhecimento de objetos na câmera (MediaPipe)
    implementation("org.maplibre.gl:android-sdk:13.8.0")
    implementation("com.google.mediapipe:tasks-vision:0.10.+")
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
