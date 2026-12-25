# CI

- `android.yml` (Android build and tests): compila o APK debug com o Gradle Wrapper, roda os testes unitários. Os testes de interface em emulador Android 14 (KVM) só rodam quando pedidos à mão, escolhendo `telefone` ou `todos` (telefone, tela pequena e tablet) em Run workflow. Publica os artefatos `jarvis-android-debug` (APK + SHA-256), `jarvis-android-test-apk`, `jarvis-android-unit-tests` e `jarvis-android-emulator-<formato>` (prints, registros e resumo).
- `jarvis-validation.yml` (JARVIS validation): validação combinada do Windows (`desktop/`, artefato `jarvis-desktop-windows`) e compilação/testes unitários Android.

Não declarar pipeline verde antes de executar build e testes em runner compatível.

## Economia de minutos

- Junte várias mudanças num envio só e suba `versionCode`/`APP_VERSION` uma única vez, no fim: cada subida monta e publica tudo de novo (uns 10 minutos).
- Emuladores (uns 16 minutos cada): só antes de uma versão importante. Comece por `telefone`.
- Mudança só de texto ou documentação: `[skip ci]` na mensagem do commit.
- Artefatos de teste duram 3 dias. A cópia definitiva de cada versão fica em Releases.
