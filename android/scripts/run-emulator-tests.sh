#!/usr/bin/env bash
# Instala o APK do JARVIS no emulador e roda os testes instrumentados.
# Uso: bash scripts/run-emulator-tests.sh <pasta-de-resultados> <full|ui>
set -u
OUT="${1:-build/emulator-results}"
SUITE="${2:-full}"
APP_APK="app/build/outputs/apk/debug/app-debug.apk"
TEST_APK="app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk"
PKG="br.com.jarvis.assistant"
RUNNER="br.com.jarvis.assistant.test/androidx.test.runner.AndroidJUnitRunner"
mkdir -p "$OUT/screenshots"
FAILED=0

adb wait-for-device
adb shell getprop ro.build.version.release > "$OUT/android-version.txt"
adb shell wm size > "$OUT/screen-size.txt"
adb shell wm density >> "$OUT/screen-size.txt"
# Ambiente de teste: o emulador do GitHub é lento ao ligar e o Android pode mostrar
# "app não está respondendo" para apps do sistema (ex.: Pixel Launcher). Esses avisos não são do JARVIS.
adb shell settings put global hide_error_dialogs 1
sleep 20
adb shell rm -rf /data/local/tmp/jarvis
adb shell mkdir -p /data/local/tmp/jarvis

echo "== Instalação do APK ==" | tee "$OUT/install.txt"
adb install -r "$APP_APK" 2>&1 | tee -a "$OUT/install.txt"
adb install -r "$TEST_APK" 2>&1 | tee -a "$OUT/install.txt"
if ! adb shell pm path "$PKG" | grep -q "package:"; then
  echo "APK não instalado" | tee -a "$OUT/install.txt"
  exit 1
fi
adb shell dumpsys package "$PKG" | grep -E "versionName|versionCode" | tee -a "$OUT/install.txt"

echo "== Abertura do app ==" | tee "$OUT/launch.txt"
adb shell am start -W -n "$PKG/.MainActivity" 2>&1 | tee -a "$OUT/launch.txt"
sleep 4
adb shell screencap -p /data/local/tmp/jarvis/00_app_aberto.png
adb shell am force-stop "$PKG"

echo "== Teste de injeção de GPS do emulador ==" | tee "$OUT/geo.txt"
adb emu geo fix -38.5014 -12.9714 2>&1 | tee -a "$OUT/geo.txt"

# Posição de teste injetada no GPS do emulador (centro de Salvador). Não é gerada pelo app.
( while true; do adb emu geo fix -38.5014 -12.9714 >/dev/null 2>&1; sleep 2; done ) &
GEO_PID=$!

run_instrumentation() {
  local name="$1"; shift
  echo "== $name ==" | tee "$OUT/$name.txt"
  adb shell am instrument -w "$@" "$RUNNER" 2>&1 | tee -a "$OUT/$name.txt"
  if grep -q "^OK (" "$OUT/$name.txt"; then
    echo "RESULTADO $name: PASSOU" | tee -a "$OUT/summary.txt"
  else
    echo "RESULTADO $name: FALHOU" | tee -a "$OUT/summary.txt"
    FAILED=1
  fi
}

adb logcat -c
if [ "$SUITE" = "full" ]; then
  # 1) Sem permissões: pedidos e recusas reais do Android.
  for p in CAMERA RECORD_AUDIO ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION POST_NOTIFICATIONS; do
    adb shell pm revoke "$PKG" "android.permission.$p" >/dev/null 2>&1 || true
  done
  run_instrumentation "testes-sem-permissao" -e class "$PKG.PermissionDeniedTest"
  # 2) Liga o serviço de acessibilidade como o proprietário faria e roda o restante.
  adb shell settings put secure enabled_accessibility_services "$PKG/$PKG.JarvisAccessibilityService"
  adb shell settings put secure accessibility_enabled 1
  sleep 8
  echo "== Acessibilidade antes dos testes =="
  adb shell settings get secure enabled_accessibility_services
  adb shell dumpsys accessibility | grep -iE "jarvis|Bound services|Enabled services|Binding services|Crashed|touch exploration|ui automation" | head -30
  adb logcat -d -s JarvisA11y:I | tail -5
  run_instrumentation "testes-instrumentados" -e notClass "$PKG.PermissionDeniedTest"
else
  run_instrumentation "testes-interface" -e class "$PKG.MainScreenTest"
fi

kill "$GEO_PID" >/dev/null 2>&1 || true
adb pull /data/local/tmp/jarvis/. "$OUT/screenshots/" >/dev/null 2>&1 || true
adb logcat -d -s JarvisTest:I TestRunner:I AndroidRuntime:E > "$OUT/logcat-testes.txt" 2>&1 || true
adb logcat -d -b crash > "$OUT/logcat-crash.txt" 2>&1 || true
ls -1 "$OUT/screenshots" > "$OUT/screenshots.txt" 2>/dev/null || true
echo "== Registro dos testes (logcat JarvisTest) =="
adb logcat -d -s JarvisTest:I JarvisA11y:I | grep -v "^---" | cut -c1-300 | head -n 400
echo "== Falhas (TestRunner) =="
grep -E "TestRunner: (started|finished|failed)" "$OUT/logcat-testes.txt" | cut -c1-200 | tail -n 80
echo "== Acessibilidade depois dos testes =="
adb shell settings get secure enabled_accessibility_services
adb shell dumpsys accessibility | grep -iE "jarvis|Bound services|Enabled services|Binding services|Crashed|ui automation" | head -30
echo "== Câmera (logcat) =="
adb logcat -d | grep -iE "CameraX|Camera2CameraImpl|CameraService|EmulatedCamera|camera.provider" | tail -n 60 | cut -c1-300
cat "$OUT/screenshots.txt"
cat "$OUT/summary.txt"
exit $FAILED
