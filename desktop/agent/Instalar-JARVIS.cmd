@echo off
setlocal
title Instalar JARVIS Desktop
cd /d "%~dp0"
if not exist "%~dp0Instalar-JARVIS.ps1" (
  echo Nao encontrei Instalar-JARVIS.ps1. Extraia o ZIP inteiro antes de instalar.
  pause
  exit /b 1
)
"%SystemRoot%\System32\WindowsPowerShell\v1.0\powershell.exe" -NoLogo -NoProfile -ExecutionPolicy Bypass -File "%~dp0Instalar-JARVIS.ps1" %*
set "JARVIS_INSTALL_EXIT=%ERRORLEVEL%"
if not "%JARVIS_INSTALL_EXIT%"=="0" (
  echo.
  echo A instalacao nao foi concluida. Veja a mensagem acima.
  pause
)
endlocal & exit /b %JARVIS_INSTALL_EXIT%
