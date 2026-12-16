# Android app

Aplicativo nativo em Kotlin + Jetpack Compose.

## Estrutura atual
- Projeto Gradle Kotlin DSL em `android/`.
- App ID: `br.com.jarvis.assistant`.
- Tela inicial com início/fim de sessão local.
- Solicitação explícita de permissões de câmera, microfone e localização.
- Diagnóstico do estado das permissões.
- Workflow de build/teste em `.github/workflows/android.yml`.

## Compilar
Requisitos: JDK 17, Android SDK API 37, Build Tools 36.0.0 e Gradle 9.6.0.

Na pasta `android`:
```bash
gradle assembleDebug testDebugUnitTest
```

O workflow do GitHub baixa Gradle 9.6.0, prepara o SDK e executa essas tarefas; o APK debug é publicado como artefato da execução quando o build passa.

## Limites desta versão
A tela inicial e os controles locais estão implementados. Câmera, reconhecimento de fala, TTS, GPS, mapas, trânsito, visão computacional e seta 3D ainda não estão conectados. O app não transmite áudio, vídeo ou localização nesta versão.

## Diretrizes
- Não colocar chaves de API no código.
- Pedir permissões no contexto de uso.
- Não executar câmera/microfone em segundo plano sem base legal/técnica e consentimento explícito.
- Testar em aparelho físico além de emulador.

## Registro de build
A compilação automatizada é acompanhada pelo workflow Android do GitHub Actions; a versão debug só será distribuída após uma execução aprovada.
