<#
Instala JARVIS para o usuário atual. Cria ícone ARC e atalhos no Desktop e Menu Iniciar.
Não exige administrador e não altera políticas permanentes do Windows.
#>
[CmdletBinding()]
param(
  [string]$InstallRoot = (Join-Path $env:LOCALAPPDATA 'Programs\JARVIS'),
  [string]$DesktopFolder = [Environment]::GetFolderPath('DesktopDirectory'),
  [string]$StartMenuFolder = (Join-Path ([Environment]::GetFolderPath('Programs')) 'JARVIS'),
  [switch]$NoLaunch
)
Set-StrictMode -Version 2.0
$ErrorActionPreference = 'Stop'

function New-JarvisIcon([string]$Path) {
  Add-Type -AssemblyName System.Drawing
  if (-not ('JarvisNativeIcon' -as [type])) {
    Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;
public static class JarvisNativeIcon {
  [DllImport("user32.dll", SetLastError=true)]
  public static extern bool DestroyIcon(IntPtr handle);
}
'@
  }
  $bmp = [System.Drawing.Bitmap]::new(256,256)
  $g = [System.Drawing.Graphics]::FromImage($bmp)
  $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
  $g.Clear([System.Drawing.Color]::FromArgb(4,10,24))
  $p1 = [System.Drawing.Pen]::new([System.Drawing.Color]::FromArgb(230,56,213,255),8)
  $p2 = [System.Drawing.Pen]::new([System.Drawing.Color]::FromArgb(190,100,235,255),4)
  $p3 = [System.Drawing.Pen]::new([System.Drawing.Color]::FromArgb(210,30,137,255),3)
  $b1 = [System.Drawing.SolidBrush]::new([System.Drawing.Color]::FromArgb(235,52,205,255))
  $b2 = [System.Drawing.SolidBrush]::new([System.Drawing.Color]::FromArgb(245,230,252,255))
  $handle = [IntPtr]::Zero
  try {
    $g.DrawEllipse($p1,12,12,232,232)
    $g.DrawEllipse($p2,42,42,172,172)
    $g.DrawEllipse($p3,66,66,124,124)
    $g.DrawArc($p1,24,24,208,208,210,95)
    $g.DrawArc($p1,24,24,208,208,25,95)
    $g.DrawArc($p3,53,53,150,150,35,110)
    $g.DrawArc($p3,53,53,150,150,215,110)
    $g.FillEllipse($b1,91,91,74,74)
    $g.FillEllipse($b2,111,111,34,34)
    $handle = $bmp.GetHicon()
    $icon = [System.Drawing.Icon]::FromHandle($handle)
    $stream = [IO.File]::Open($Path,[IO.FileMode]::Create,[IO.FileAccess]::Write)
    try { $icon.Save($stream) } finally { $stream.Dispose(); $icon.Dispose() }
  } finally {
    if ($handle -ne [IntPtr]::Zero) { [void][JarvisNativeIcon]::DestroyIcon($handle) }
    $b1.Dispose(); $b2.Dispose(); $p1.Dispose(); $p2.Dispose(); $p3.Dispose()
    $g.Dispose(); $bmp.Dispose()
  }
}

function New-JarvisShortcut([string]$ShortcutPath,[string]$TargetPath,[string]$WorkingDirectory,[string]$IconPath) {
  $shell = New-Object -ComObject WScript.Shell
  $shortcut = $null
  try {
    $shortcut = $shell.CreateShortcut($ShortcutPath)
    $shortcut.TargetPath = $TargetPath
    $shortcut.WorkingDirectory = $WorkingDirectory
    $shortcut.IconLocation = "$IconPath,0"
    $shortcut.Description = 'Iniciar JARVIS Desktop'
    $shortcut.Save()
  } finally {
    if ($shortcut) { [void][Runtime.InteropServices.Marshal]::FinalReleaseComObject($shortcut) }
    [void][Runtime.InteropServices.Marshal]::FinalReleaseComObject($shell)
  }
}

try {
  $sourceRoot = [IO.Path]::GetFullPath($PSScriptRoot)
  $destinationRoot = [IO.Path]::GetFullPath($InstallRoot)
  foreach ($name in @('JARVIS-Desktop.exe','Iniciar-JARVIS.cmd','Iniciar-JARVIS.ps1')) {
    if (-not (Test-Path -LiteralPath (Join-Path $sourceRoot $name) -PathType Leaf)) {
      throw "Pacote incompleto: $name não foi encontrado. Extraia o ZIP inteiro."
    }
  }
  $abertos = @(Get-Process -Name 'JARVIS-Desktop' -ErrorAction SilentlyContinue)
  if ($abertos.Count -gt 0) {
    # Fecha o JARVIS antigo sozinho: o Windows não deixa trocar um programa que está aberto.
    Write-Host 'Fechando o JARVIS que estava aberto para instalar a versão nova...' -ForegroundColor Yellow
    foreach ($p in $abertos) { try { $p.Kill(); [void]$p.WaitForExit(10000) } catch { } }
    if (@(Get-Process -Name 'JARVIS-Desktop' -ErrorAction SilentlyContinue).Count -gt 0) {
      throw 'Não consegui fechar o JARVIS que está aberto. Feche a janela preta do JARVIS e execute o instalador novamente.'
    }
  }
  New-Item -ItemType Directory -Force -Path $destinationRoot | Out-Null
  foreach ($name in @('JARVIS-Desktop.exe','Iniciar-JARVIS.cmd','Iniciar-JARVIS.ps1','Instalar-JARVIS.cmd','Instalar-JARVIS.ps1','LEIA-ME.txt','VERSAO.txt','atualizacao.json')) {
    $src = Join-Path $sourceRoot $name
    $dst = Join-Path $destinationRoot $name
    if ((Test-Path -LiteralPath $src -PathType Leaf) -and ([IO.Path]::GetFullPath($src) -ne [IO.Path]::GetFullPath($dst))) {
      Copy-Item -LiteralPath $src -Destination $dst -Force
    }
  }
  $iconPath = Join-Path $destinationRoot 'JARVIS.ico'
  New-JarvisIcon $iconPath
  if ([string]::IsNullOrWhiteSpace($DesktopFolder) -or [string]::IsNullOrWhiteSpace($StartMenuFolder)) {
    throw 'O Windows não informou o caminho da Área de Trabalho ou do Menu Iniciar.'
  }
  New-Item -ItemType Directory -Force -Path $DesktopFolder | Out-Null
  New-Item -ItemType Directory -Force -Path $StartMenuFolder | Out-Null
  $launcher = Join-Path $destinationRoot 'Iniciar-JARVIS.cmd'
  New-JarvisShortcut (Join-Path $DesktopFolder 'JARVIS.lnk') $launcher $destinationRoot $iconPath
  New-JarvisShortcut (Join-Path $StartMenuFolder 'JARVIS.lnk') $launcher $destinationRoot $iconPath

  Write-Host ''
  Write-Host 'JARVIS instalado com sucesso.' -ForegroundColor Cyan
  Write-Host "Atalho criado na Área de Trabalho: $(Join-Path $DesktopFolder 'JARVIS.lnk')" -ForegroundColor Green
  Write-Host "Atalho criado no Menu Iniciar: $(Join-Path $StartMenuFolder 'JARVIS.lnk')" -ForegroundColor Green
  if (-not $NoLaunch) {
    $startInfo = [Diagnostics.ProcessStartInfo]::new()
    $startInfo.FileName = $launcher
    $startInfo.WorkingDirectory = $destinationRoot
    $startInfo.UseShellExecute = $true
    [void][Diagnostics.Process]::Start($startInfo)
  }
} catch {
  Write-Host "Falha na instalação: $($_.Exception.Message)" -ForegroundColor Red
  exit 1
}
