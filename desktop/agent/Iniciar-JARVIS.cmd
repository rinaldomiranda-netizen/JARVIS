@echo off
setlocal
title JARVIS Desktop
rem ------------------------------------------------------------------
rem  Inicia o JARVIS Desktop com dois cliques.
rem  -ExecutionPolicy Bypass vale somente para esta execucao do
rem  PowerShell; nenhuma configuracao do Windows e alterada.
rem ------------------------------------------------------------------
cd /d "%~dp0"
if not exist "%~dp0JARVIS-Desktop.exe" (
  echo.
  echo  Nao encontrei o JARVIS-Desktop.exe nesta pasta.
  echo  Extraia o arquivo ZIP inteiro e abra o Iniciar-JARVIS.cmd de dentro da pasta extraida.
  echo.
  pause
  exit /b 1
)
if not exist "%~dp0Iniciar-JARVIS.ps1" (
  echo.
  echo  Nao encontrei o Iniciar-JARVIS.ps1 nesta pasta.
  echo.
  pause
  exit /b 1
)
"%SystemRoot%\System32\WindowsPowerShell\v1.0\powershell.exe" -NoLogo -NoProfile -ExecutionPolicy Bypass -File "%~dp0Iniciar-JARVIS.ps1" %*
set "JARVIS_EXIT=%ERRORLEVEL%"
endlocal & exit /b %JARVIS_EXIT%
