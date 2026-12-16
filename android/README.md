# Android app

Aplicativo nativo em Kotlin + Jetpack Compose.

## Estrutura atual
- Projeto Gradle Kotlin DSL em `android/`.
- App ID: `br.com.jarvis.assistant`.
- Tela inicial com início/fim de sessão local.
- Solicitação explícita de permissões de câmera, microfone e localização.
- Diagnóstico do estado das permissões.
- Serviço de acessibilidade Android com ativação manual e painel de ações (toque, rolagem, voltar, início, recentes e digitação em campo focado).
- Comandos de voz pt-BR básicos com resposta TTS (voltar, início, recentes e rolagem).
- Prévia da câmera traseira via CameraX com OCR local ML Kit; somente durante sessão ativa e permissão concedida.
- Consulta pontual de GPS e envio de destino para o Google Maps externo.
- Workflow de build/teste em `.github/workflows/android.yml`.

## Compilar
Requisitos: JDK 17, Android SDK API 36, Build Tools 36.0.0 e Gradle 9.6.0.

Na pasta `android`:
```bash
gradle assembleDebug testDebugUnitTest
```

O workflow do GitHub baixa Gradle 9.6.0, prepara o SDK e executa essas tarefas; o APK debug é publicado como artefato da execução quando o build passa.

## Limites desta versão
A compilação `assembleDebug` e os testes unitários `testDebugUnitTest` passaram no GitHub Actions no commit `ea7e2d06c103db2b2ffdc37208c154e187c321d6`; o artefato APK debug foi gerado. Isso confirma compilação e testes automatizados, mas ainda não valida instalação e uso em aparelho físico. Não há conversa contextual, reconhecimento de semáforos/faixas/obstáculos, navegação interna, trânsito integrado, seta 3D, espelhamento de tela do celular ou pareamento com desktop. A câmera e o GPS são processados localmente; o reconhecimento de fala usa o serviço configurado no Android, que pode aplicar sua própria política de processamento.

## Diretrizes
- Não colocar chaves de API no código.
- Pedir permissões no contexto de uso.
- Não executar câmera/microfone em segundo plano sem base legal/técnica e consentimento explícito.
- Testar em aparelho físico além de emulador.

## Registro de build
Os workflows `android.yml` e `jarvis-validation.yml` estão no repositório. Build e testes Android confirmados com sucesso na execução `49892820488`; APK `jarvis-android-debug` gerado. O teste em aparelho físico continua pendente.
