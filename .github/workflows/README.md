# CI

- `android.yml` (Android build and tests): compila o APK debug com o Gradle Wrapper, roda os testes unitários, gera o APK de testes e executa os testes de interface em emulador Android 14 (KVM) em três formatos: telefone (suíte completa), tela pequena e tablet. Publica os artefatos `jarvis-android-debug` (APK + SHA-256), `jarvis-android-test-apk`, `jarvis-android-unit-tests` e `jarvis-android-emulator-<formato>` (prints, registros e resumo).
- `jarvis-validation.yml` (JARVIS validation): validação combinada do Windows (`desktop/`, artefato `jarvis-desktop-windows`) e compilação/testes unitários Android.

Não declarar pipeline verde antes de executar build e testes em runner compatível.
