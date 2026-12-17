<#
.SYNOPSIS
    Inicia o JARVIS Desktop com um token novo e seguro.

.DESCRIPTION
    - Procura JARVIS-Desktop.exe na mesma pasta deste arquivo.
    - Gera um token aleatório de 256 bits a cada execução.
    - Entrega o token somente ao processo do JARVIS (nada é salvo em disco,
      no executável ou nas variáveis permanentes do Windows).
    - Espera o serviço responder, confirma a autenticação e abre o painel.
    - Ao encerrar (tecla Q), desliga o JARVIS com segurança e limpa o token.

    Não altera a política de execução do PowerShell. O Iniciar-JARVIS.cmd usa
    uma exceção válida apenas para esta execução (-ExecutionPolicy Bypass).

.PARAMETER SemNavegador
    Não abre o painel no navegador automaticamente.

.PARAMETER AutoTeste
    Modo de verificação automática (usado no GitHub Actions): inicia o JARVIS,
    testa autenticação e bloqueios, desliga e retorna 0 (aprovado) ou 1 (falha).
    Neste modo o token não é exibido.

.PARAMETER Porta
    Porta local preferida. Se estiver ocupada, a próxima livre é usada.

.PARAMETER SemAtualizar
    Não procura versão nova ao abrir.

.NOTES
    Entrada sem copiar a chave: a janela do JARVIS abre com um bilhete de uso
    único (vale 60 segundos) no fragmento do endereço (#t=...), que o navegador
    não envia ao servidor. A interface troca o bilhete pela chave e apaga o
    bilhete do endereço. A chave continua disponível pela tecla T.

    Atualização automática: se existir o arquivo atualizacao.json nesta pasta,
    o JARVIS confere a versão publicada, baixa o pacote novo, confere o SHA-256,
    troca os arquivos e se reinicia. Sem internet, segue com a versão atual.
#>
[CmdletBinding()]
param(
    [switch]$SemNavegador,
    [switch]$AutoTeste,
    [ValidateRange(1024, 65000)]
    [int]$Porta = 8765,
    [switch]$SemAtualizar
)

Set-StrictMode -Version 2.0
$ErrorActionPreference = 'Stop'

try { [Console]::OutputEncoding = [System.Text.Encoding]::UTF8 } catch { }
try { $Host.UI.RawUI.WindowTitle = 'JARVIS Desktop' } catch { }

# Requests to 127.0.0.1 must never go through a proxy (Windows PowerShell 5.1).
# This only affects this PowerShell process.
try { [System.Net.WebRequest]::DefaultWebProxy = New-Object System.Net.WebProxy } catch { }

$script:Pasta = $PSScriptRoot
$script:Exe = Join-Path $script:Pasta 'JARVIS-Desktop.exe'
$script:Token = $null
$script:Processo = $null
$script:BaseUrl = $null
$script:TecladoAtivo = $false

function Write-Linha([string]$Texto, [string]$Cor = 'Gray') {
    Write-Host $Texto -ForegroundColor $Cor
}

function New-JarvisToken {
    # 32 bytes = 256 bits from the operating system's cryptographic generator.
    $bytes = New-Object byte[] 32
    $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    $texto = -join ($bytes | ForEach-Object { $_.ToString('x2') })
    [Array]::Clear($bytes, 0, $bytes.Length)
    return $texto
}

function Test-PortaLivre([int]$Numero) {
    $listener = $null
    try {
        $listener = New-Object System.Net.Sockets.TcpListener([System.Net.IPAddress]::Loopback, $Numero)
        $listener.Start()
        return $true
    } catch {
        return $false
    } finally {
        if ($listener) { try { $listener.Stop() } catch { } }
    }
}

function Find-PortaLivre([int]$Inicial) {
    for ($p = $Inicial; $p -lt ($Inicial + 25); $p++) {
        if (Test-PortaLivre $p) { return $p }
    }
    throw "Nenhuma porta livre encontrada entre $Inicial e $($Inicial + 24)."
}

function Invoke-Jarvis {
    param(
        [string]$Metodo = 'GET',
        [string]$Caminho,
        [string]$ComToken,
        [string]$Json,
        [int]$Tempo = 5
    )
    $parametros = @{
        Uri             = $script:BaseUrl + $Caminho
        Method          = $Metodo
        UseBasicParsing = $true
        TimeoutSec      = $Tempo
    }
    if ($ComToken) { $parametros.Headers = @{ 'X-Jarvis-Token' = $ComToken } }
    if ($Json) {
        $parametros.Body = [System.Text.Encoding]::UTF8.GetBytes($Json)
        $parametros.ContentType = 'application/json; charset=utf-8'
    }
    if ($PSVersionTable.PSVersion.Major -ge 6) { $parametros.NoProxy = $true }
    return Invoke-WebRequest @parametros
}

function Get-CodigoHttp {
    param([string]$Metodo = 'GET', [string]$Caminho, [string]$ComToken, [string]$Json)
    try {
        $resposta = Invoke-Jarvis -Metodo $Metodo -Caminho $Caminho -ComToken $ComToken -Json $Json
        return [int]$resposta.StatusCode
    } catch {
        $resp = $null
        if ($_.Exception -and ($_.Exception.PSObject.Properties.Name -contains 'Response')) { $resp = $_.Exception.Response }
        if ($resp) { return [int]$resp.StatusCode }
        return -1
    }
}

function Start-JarvisProcesso([int]$NumeroPorta) {
    $psi = New-Object System.Diagnostics.ProcessStartInfo
    $psi.FileName = $script:Exe
    $psi.WorkingDirectory = $script:Pasta
    $psi.UseShellExecute = $false
    # The token exists only in the environment block of the JARVIS process.
    $psi.EnvironmentVariables['JARVIS_CONTROL_TOKEN'] = $script:Token
    $psi.EnvironmentVariables['JARVIS_DESKTOP_PORT'] = [string]$NumeroPorta
    try {
        return [System.Diagnostics.Process]::Start($psi)
    } finally {
        $psi.EnvironmentVariables.Remove('JARVIS_CONTROL_TOKEN')
    }
}

function Wait-JarvisPronto([int]$Segundos = 90) {
    $limite = (Get-Date).AddSeconds($Segundos)
    while ((Get-Date) -lt $limite) {
        if ($script:Processo.HasExited) {
            throw "O JARVIS fechou durante a inicialização (código $($script:Processo.ExitCode))."
        }
        try {
            $resposta = Invoke-Jarvis -Caminho '/status' -Tempo 2
            $dados = $resposta.Content | ConvertFrom-Json
            if ($dados.name -eq 'JARVIS Desktop Control') { return $dados }
        } catch { }
        Start-Sleep -Milliseconds 500
    }
    throw "O JARVIS não respondeu em $Segundos segundos."
}

function Stop-Jarvis {
    $p = $script:Processo
    if (-not $p) { return }
    if (-not $p.HasExited -and $script:Token) {
        try { [void](Invoke-Jarvis -Metodo 'POST' -Caminho '/shutdown' -ComToken $script:Token -Tempo 5) } catch { }
        [void]$p.WaitForExit(15000)
    }
    if (-not $p.HasExited) {
        Write-Linha 'Forçando o encerramento do JARVIS...' 'Yellow'
        try { & taskkill.exe /PID $p.Id /T /F 2>$null | Out-Null } catch { }
        [void]$p.WaitForExit(5000)
    }
}

function Clear-JarvisAmbiente {
    $script:Token = $null
    Remove-Item -Path 'Env:JARVIS_CONTROL_TOKEN' -ErrorAction SilentlyContinue
    Remove-Item -Path 'Env:JARVIS_DESKTOP_PORT' -ErrorAction SilentlyContinue
    if ($script:TecladoAtivo) {
        try { [Console]::TreatControlCAsInput = $false } catch { }
    }
    [GC]::Collect()
}

function Show-Token {
    Write-Host ''
    Write-Linha '  CHAVE DESTA EXECUÇÃO (cole no campo CHAVE DE ACESSO da interface):' 'Cyan'
    Write-Host ''
    Write-Host ('  ' + $script:Token) -ForegroundColor Yellow
    Write-Host ''
    Write-Linha '  Para copiar: selecione o token com o mouse e pressione Enter (ou clique com o botão direito).' 'DarkGray'
    Write-Linha '  O token muda a cada inicialização e não é salvo em lugar nenhum.' 'DarkGray'
    Write-Host ''
}

function Show-Menu {
    Write-Linha '  Teclas:  [A] abrir a interface   [T] mostrar a chave   [Q] encerrar o JARVIS' 'Cyan'
    Write-Host ''
}

function Get-VersaoLocal {
    $arquivo = Join-Path $script:Pasta 'VERSAO.txt'
    if (Test-Path -LiteralPath $arquivo -PathType Leaf) {
        $texto = (Get-Content -LiteralPath $arquivo -Raw).Trim()
        $versao = $null
        if ([Version]::TryParse($texto, [ref]$versao)) { return $versao }
    }
    return [Version]'0.0.0'
}

function Stop-JarvisAntigo {
    # Fecha um JARVIS desta mesma pasta que ficou aberto: o Windows não deixa trocar um programa em uso.
    $alvo = [IO.Path]::GetFullPath($script:Exe)
    foreach ($p in @(Get-Process -Name 'JARVIS-Desktop' -ErrorAction SilentlyContinue)) {
        $caminho = $null
        try { $caminho = $p.Path } catch { }
        if ($caminho -and ([IO.Path]::GetFullPath($caminho) -ieq $alvo)) {
            Write-Linha '  Fechando o JARVIS que estava aberto para instalar a versão nova...' 'Gray'
            try { $p.Kill(); [void]$p.WaitForExit(10000) } catch { }
        }
    }
}

function Update-Jarvis {
    # Retorna $true quando instalou uma versão nova (o chamador reinicia o JARVIS).
    $config = Join-Path $script:Pasta 'atualizacao.json'
    if (-not (Test-Path -LiteralPath $config -PathType Leaf)) {
        Write-Linha '  Atualização automática desligada: falta o arquivo atualizacao.json nesta pasta.' 'Yellow'
        return $false
    }
    try {
        # O GitHub só aceita conexões seguras TLS 1.2 ou mais novas; o PowerShell do Windows
        # nem sempre liga isso sozinho, e aí a atualização falhava sem baixar nada.
        try { [Net.ServicePointManager]::SecurityProtocol = [Net.ServicePointManager]::SecurityProtocol -bor [Net.SecurityProtocolType]::Tls12 } catch { }
        $origem = (Get-Content -LiteralPath $config -Raw | ConvertFrom-Json).manifesto
        if (-not $origem -or -not ([string]$origem).StartsWith('https://')) { return $false }
        $parametros = @{ Uri = $origem; UseBasicParsing = $true; TimeoutSec = 10; Headers = @{ 'Cache-Control' = 'no-cache' } }
        $manifesto = (Invoke-WebRequest @parametros).Content | ConvertFrom-Json
        $nova = $null
        if (-not [Version]::TryParse([string]$manifesto.versao, [ref]$nova)) { return $false }
        $atual = Get-VersaoLocal
        if ($nova -le $atual) {
            Write-Linha "  JARVIS em dia (versão $atual)." 'DarkGray'
            return $false
        }
        $url = [string]$manifesto.windows.url
        $hashEsperado = ([string]$manifesto.windows.sha256).Trim().ToUpperInvariant()
        if (-not $url.StartsWith('https://') -or $hashEsperado -notmatch '^[0-9A-F]{64}$') { return $false }

        Write-Host ''
        Write-Linha "  Atualizando o JARVIS: versão $atual para $nova..." 'Cyan'
        $temp = Join-Path ([System.IO.Path]::GetTempPath()) ('JARVIS-atualizacao-' + [Guid]::NewGuid().ToString('N'))
        New-Item -ItemType Directory -Path $temp | Out-Null
        try {
            $zip = Join-Path $temp 'pacote.zip'
            Invoke-WebRequest -Uri $url -OutFile $zip -UseBasicParsing -TimeoutSec 600
            $hash = (Get-FileHash -LiteralPath $zip -Algorithm SHA256).Hash.ToUpperInvariant()
            if ($hash -ne $hashEsperado) { throw 'o arquivo baixado não confere com o SHA-256 publicado' }
            $destino = Join-Path $temp 'novo'
            Expand-Archive -LiteralPath $zip -DestinationPath $destino -Force
            foreach ($necessario in @('JARVIS-Desktop.exe', 'Iniciar-JARVIS.ps1', 'Iniciar-JARVIS.cmd', 'VERSAO.txt')) {
                if (-not (Test-Path -LiteralPath (Join-Path $destino $necessario) -PathType Leaf)) { throw "o pacote novo não tem $necessario" }
            }
            Stop-JarvisAntigo
            Get-ChildItem -LiteralPath $destino -Force | Copy-Item -Destination $script:Pasta -Recurse -Force
        } finally {
            Remove-Item -LiteralPath $temp -Recurse -Force -ErrorAction SilentlyContinue
        }
        Write-Linha "  JARVIS atualizado para a versão $nova. Reiniciando..." 'Green'
        return $true
    } catch {
        Write-Linha ('  Não consegui atualizar agora (' + $_.Exception.Message + '). Seguindo com a versão atual.') 'Yellow'
        Start-Sleep -Seconds 4
        return $false
    }
}

function Get-JarvisBilhete {
    try {
        $resposta = Invoke-Jarvis -Metodo 'POST' -Caminho '/session/ticket' -ComToken $script:Token
        return ($resposta.Content | ConvertFrom-Json).ticket
    } catch {
        return $null
    }
}

function Open-JarvisJanela {
    # Abre a interface numa janela própria, sem barra de endereço (modo aplicativo do Edge ou do Chrome).
    # Se nenhum dos dois for encontrado, usa o navegador padrão.
    $url = "$($script:BaseUrl)/"
    # A janela abre já autorizada por um bilhete de uso único (a chave não vai no endereço).
    $bilhete = Get-JarvisBilhete
    if ($bilhete -and $bilhete -match '^[A-Za-z0-9_-]{20,100}$') { $url = "$($script:BaseUrl)/#t=$bilhete" }
    $candidatos = @(
        (Join-Path ${env:ProgramFiles(x86)} 'Microsoft\Edge\Application\msedge.exe'),
        (Join-Path $env:ProgramFiles 'Microsoft\Edge\Application\msedge.exe'),
        (Join-Path $env:LOCALAPPDATA 'Microsoft\Edge\Application\msedge.exe'),
        (Join-Path $env:ProgramFiles 'Google\Chrome\Application\chrome.exe'),
        (Join-Path ${env:ProgramFiles(x86)} 'Google\Chrome\Application\chrome.exe'),
        (Join-Path $env:LOCALAPPDATA 'Google\Chrome\Application\chrome.exe')
    )
    foreach ($navegador in $candidatos) {
        if ($navegador -and (Test-Path -LiteralPath $navegador -PathType Leaf)) {
            try {
                Start-Process -FilePath $navegador -ArgumentList @("--app=$url", '--start-maximized', '--new-window') | Out-Null
                return 'janela'
            } catch { }
        }
    }
    Start-Process "$($script:BaseUrl)/"
    return 'navegador'
}

function Invoke-AutoTeste {
    $falhas = 0
    function Confere([string]$Nome, [bool]$Ok) {
        if ($Ok) { Write-Linha "  [OK]    $Nome" 'Green' } else { Write-Linha "  [FALHA] $Nome" 'Red'; $script:FalhasAutoTeste++ }
    }
    $script:FalhasAutoTeste = 0

    $status = Invoke-Jarvis -Caminho '/status'
    Confere 'Status responde como JARVIS Desktop Control' (($status.Content | ConvertFrom-Json).name -eq 'JARVIS Desktop Control')
    Confere 'Status não revela o token' (-not $status.Content.Contains($script:Token))
    Confere 'Servidor ouvindo em 127.0.0.1' (($status.Content | ConvertFrom-Json).host -eq '127.0.0.1')
    Confere 'Painel abre (GET /)' ((Get-CodigoHttp -Caminho '/') -eq 200)
    Confere 'Arquivos da interface são servidos (GET /ui/js/app.js)' ((Get-CodigoHttp -Caminho '/ui/js/app.js') -eq 200)
    Confere 'Arquivo fora da interface é bloqueado (404)' ((Get-CodigoHttp -Caminho '/ui/../main.py') -eq 404)
    Confere 'Telemetria sem token é recusada (401)' ((Get-CodigoHttp -Caminho '/telemetry') -eq 401)
    Confere 'Telemetria com token responde' ((Get-CodigoHttp -Caminho '/telemetry' -ComToken $script:Token) -eq 200)
    Confere 'Token correto é aceito' ((Get-CodigoHttp -Caminho '/session' -ComToken $script:Token) -eq 200)
    Confere 'Token errado é recusado (401)' ((Get-CodigoHttp -Caminho '/session' -ComToken ('0' * 64)) -eq 401)
    Confere 'Sem token é recusado (401)' ((Get-CodigoHttp -Caminho '/session') -eq 401)
    Confere 'Token incompleto é recusado (401)' ((Get-CodigoHttp -Caminho '/session' -ComToken $script:Token.Substring(1)) -eq 401)
    $bilhete = Get-JarvisBilhete
    Confere 'Bilhete de entrada é criado com o token' ([bool]$bilhete)
    Confere 'Bilhete troca pela chave uma vez' ((Get-CodigoHttp -Metodo 'POST' -Caminho '/session/redeem' -Json ('{"ticket":"' + $bilhete + '"}')) -eq 200)
    Confere 'Bilhete usado não vale de novo (401)' ((Get-CodigoHttp -Metodo 'POST' -Caminho '/session/redeem' -Json ('{"ticket":"' + $bilhete + '"}')) -eq 401)
    Confere 'Bilhete sem token é recusado (401)' ((Get-CodigoHttp -Metodo 'POST' -Caminho '/session/ticket') -eq 401)
    Confere 'Área Desenvolvedor RMD exige senha (403)' ((Get-CodigoHttp -Caminho '/dev/ajustes' -ComToken $script:Token) -eq 403)
    Confere 'Senha errada do Desenvolvedor RMD é recusada (403)' ((Get-CodigoHttp -Metodo 'POST' -Caminho '/dev/login' -ComToken $script:Token -Json '{"senha":"errada"}') -eq 403)
    Confere 'Cérebro sem token é recusado (401)' ((Get-CodigoHttp -Metodo 'POST' -Caminho '/brain/conversar' -Json '{"texto":"oi"}') -eq 401)
    $cerebro = Invoke-Jarvis -Metodo 'POST' -Caminho '/brain/conversar' -ComToken $script:Token -Json '{"texto":"oi"}'
    Confere 'Cérebro responde (sem chave do Gemini, avisa e segue com comandos fixos)' ($cerebro.StatusCode -eq 200)
    Confere 'Clique sem token é recusado (401)' ((Get-CodigoHttp -Metodo 'POST' -Caminho '/click' -Json '{"x":1,"y":1}') -eq 401)
    Confere 'Listar a pasta do usuário funciona' ((Get-CodigoHttp -Metodo 'POST' -Caminho '/list-dir' -ComToken $script:Token -Json '{"path":"."}') -eq 200)
    Confere 'Pasta acima da pasta do usuário é bloqueada (403)' ((Get-CodigoHttp -Metodo 'POST' -Caminho '/list-dir' -ComToken $script:Token -Json '{"path":"../.."}') -eq 403)
    Confere 'Caminho absoluto C:\Windows é bloqueado (403)' ((Get-CodigoHttp -Metodo 'POST' -Caminho '/list-dir' -ComToken $script:Token -Json '{"path":"C:\\Windows"}') -eq 403)
    Confere 'Programa fora da lista (cmd) é recusado (422)' ((Get-CodigoHttp -Metodo 'POST' -Caminho '/open-app' -ComToken $script:Token -Json '{"app":"cmd"}') -eq 422)
    Confere 'Endereço file:// é recusado (422)' ((Get-CodigoHttp -Metodo 'POST' -Caminho '/open-url' -ComToken $script:Token -Json '{"url":"file:///C:/Windows/win.ini"}') -eq 422)
    Confere 'Atalho fora da lista (Win+R) é recusado (422)' ((Get-CodigoHttp -Metodo 'POST' -Caminho '/hotkey' -ComToken $script:Token -Json '{"keys":["win","r"]}') -eq 422)
    Confere 'Token não está no ambiente do inicializador' ([string]::IsNullOrEmpty([Environment]::GetEnvironmentVariable('JARVIS_CONTROL_TOKEN', 'Process')))
    Confere 'Token não foi gravado nas variáveis do usuário' ([string]::IsNullOrEmpty([Environment]::GetEnvironmentVariable('JARVIS_CONTROL_TOKEN', 'User')))
    Confere 'Token não foi gravado nas variáveis da máquina' ([string]::IsNullOrEmpty([Environment]::GetEnvironmentVariable('JARVIS_CONTROL_TOKEN', 'Machine')))
    $arquivosComToken = @(Get-ChildItem -LiteralPath $script:Pasta -File -ErrorAction SilentlyContinue | Where-Object { $_.Length -lt 5MB } | Where-Object { (Get-Content -LiteralPath $_.FullName -Raw -ErrorAction SilentlyContinue) -match $script:Token })
    Confere 'Token não foi salvo em arquivos da pasta' ($arquivosComToken.Count -eq 0)

    $inicio = Get-Date
    Confere 'Desligamento seguro aceito' ((Get-CodigoHttp -Metodo 'POST' -Caminho '/shutdown' -ComToken $script:Token) -eq 200)
    $encerrou = $script:Processo.WaitForExit(20000)
    Confere ('JARVIS encerrou sozinho após o pedido ({0:N1} s)' -f ((Get-Date) - $inicio).TotalSeconds) $encerrou
    return $script:FalhasAutoTeste
}

# ---------------------------------------------------------------------------
$codigoSaida = 0
try {
    Write-Host ''
    Write-Linha '  ==============================================' 'Cyan'
    Write-Linha '        J A R V I S   ·   D E S K T O P' 'Cyan'
    Write-Linha '  ==============================================' 'Cyan'
    Write-Host ''

    if (-not (Test-Path -LiteralPath $script:Exe -PathType Leaf)) {
        throw "Não encontrei o JARVIS-Desktop.exe nesta pasta: $($script:Pasta). Extraia o ZIP inteiro antes de iniciar."
    }
    Write-Linha ('  Versão instalada: ' + (Get-VersaoLocal)) 'DarkGray'

    if (-not $AutoTeste -and -not $SemAtualizar) {
        if (Update-Jarvis) {
            $argumentos = @('-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', (Join-Path $script:Pasta 'Iniciar-JARVIS.ps1'), '-SemAtualizar')
            if ($SemNavegador) { $argumentos += '-SemNavegador' }
            Start-Process -FilePath 'powershell.exe' -ArgumentList $argumentos | Out-Null
            exit 0
        }
    }

    $portaUsada = Find-PortaLivre $Porta
    if ($portaUsada -ne $Porta) {
        Write-Linha "  A porta $Porta está ocupada (talvez outro JARVIS já esteja aberto). Usando a porta $portaUsada." 'Yellow'
    }
    $script:BaseUrl = "http://127.0.0.1:$portaUsada"
    $script:Token = New-JarvisToken

    Write-Linha '  Iniciando o JARVIS...' 'Gray'
    $script:Processo = Start-JarvisProcesso $portaUsada
    [void](Wait-JarvisPronto 90)
    Write-Linha "  Serviço ativo em $($script:BaseUrl) (somente neste computador)." 'Green'

    if ((Get-CodigoHttp -Caminho '/session' -ComToken $script:Token) -ne 200) {
        throw 'O JARVIS respondeu, mas não aceitou o token gerado. Feche esta janela e tente de novo.'
    }
    Write-Linha '  Autenticação confirmada.' 'Green'

    if ($AutoTeste) {
        Write-Linha ('  Token gerado: {0} caracteres hexadecimais (256 bits); não exibido no modo de teste.' -f $script:Token.Length) 'Gray'
        Write-Host ''
        $falhas = Invoke-AutoTeste
        Write-Host ''
        if ($falhas -eq 0) { Write-Linha '  AUTOTESTE APROVADO' 'Green' } else { Write-Linha "  AUTOTESTE REPROVADO: $falhas falha(s)" 'Red'; $codigoSaida = 1 }
    } else {
        if ($SemNavegador) { Show-Token }
        else { Write-Linha '  A interface abre já autorizada. Se ela pedir a chave, aperte T aqui para ver a chave.' 'Gray' }
        if (-not $SemNavegador) {
            if ((Open-JarvisJanela) -eq 'janela') { Write-Linha '  Interface aberta em janela própria.' 'Green' }
            else { Write-Linha '  Interface aberta no navegador padrão.' 'Green' }
        } else {
            Write-Linha "  Abra o painel em: $($script:BaseUrl)/" 'Green'
        }
        Write-Host ''
        Show-Menu

        try {
            [Console]::TreatControlCAsInput = $true
            $script:TecladoAtivo = $true
        } catch {
            $script:TecladoAtivo = $false
        }

        if ($script:TecladoAtivo) {
            while (-not $script:Processo.HasExited) {
                if ([Console]::KeyAvailable) {
                    $tecla = [Console]::ReadKey($true)
                    $ctrl = ($tecla.Modifiers -band [ConsoleModifiers]::Control) -ne 0
                    if ($tecla.Key -eq [ConsoleKey]::Q) { break }
                    elseif ($tecla.Key -eq [ConsoleKey]::A) { [void](Open-JarvisJanela); Write-Linha '  Interface aberta novamente.' 'Gray' }
                    elseif ($tecla.Key -eq [ConsoleKey]::T) { Show-Token }
                    elseif ($ctrl -and $tecla.Key -eq [ConsoleKey]::C) { Write-Linha '  Para encerrar o JARVIS, pressione Q.' 'Yellow' }
                }
                Start-Sleep -Milliseconds 200
            }
        } else {
            Write-Linha '  Feche esta janela ou pressione Ctrl+C para encerrar.' 'Gray'
            $script:Processo.WaitForExit()
        }

        if ($script:Processo.HasExited) {
            Write-Linha '  O JARVIS foi desligado pelo painel.' 'Gray'
        }
    }
} catch {
    $codigoSaida = 1
    Write-Host ''
    Write-Linha ('  ERRO: ' + $_.Exception.Message) 'Red'
} finally {
    Write-Linha '  Encerrando o JARVIS com segurança...' 'Gray'
    Stop-Jarvis
    Clear-JarvisAmbiente
    Write-Linha '  JARVIS encerrado. Token descartado.' 'Green'
}

if ($codigoSaida -ne 0 -and -not $AutoTeste) {
    Write-Host ''
    Write-Linha '  Pressione qualquer tecla para fechar.' 'Gray'
    try { [void][Console]::ReadKey($true) } catch { }
}
exit $codigoSaida
