# JARVIS Desktop Control — protótipo inicial

Este módulo inicia a implementação real do controle do computador Windows.

## O que já está implementado no código

- API local para consultar o estado do agente.
- Captura da tela principal em JPEG.
- Clique esquerdo/direito/meio com validação de coordenadas.
- Digitação de texto.
- Atalhos de teclado por lista permitida.
- Movimento do ponteiro e rolagem vertical.
- Abertura autenticada de Bloco de Notas, Calculadora e Explorador de Arquivos por lista permitida.
- Abertura de endereços HTTP/HTTPS no navegador padrão, rejeitando outros esquemas.
- Listagem autenticada de até 200 itens na pasta do usuário; bloqueia caminhos fora dela e não lê conteúdo dos arquivos.
- Abertura de pastas e documentos comuns a partir da lista, limitada à pasta do usuário e a extensões permitidas; executáveis e scripts são recusados.
- Painel web local em `/` com captura de tela, modo clique/mover, digitação, atalhos, rolagem, abertura de aplicativos e URLs; todos os controles ficam bloqueados até autenticação.
- Autenticação por token e limite de escuta em `127.0.0.1` (não expõe controle pela rede).
- Failsafe do PyAutoGUI: mover o ponteiro ao canto superior esquerdo interrompe ações PyAutoGUI.

## Instalação no Windows

Requer Python 3.11 ou superior para execução pelo código-fonte. Também será publicado um executável Windows `JARVIS-Desktop.exe` como artefato do workflow após a validação da etapa de empacotamento.

```powershell
cd desktop/agent
py -m venv .venv
.\.venv\Scripts\Activate.ps1
pip install -r requirements.txt
$env:JARVIS_CONTROL_TOKEN = "defina-um-token-local-forte"
py main.py
```

O painel ficará em `http://127.0.0.1:8765` e a API em `http://127.0.0.1:8765`. O token deve ser mantido apenas na máquina do proprietário.

### Executável Windows

O workflow `JARVIS validation` empacota o agente em `JARVIS-Desktop.exe` usando PyInstaller e publica o arquivo como artefato `jarvis-desktop-windows`. Para usar, defina `JARVIS_CONTROL_TOKEN` no ambiente antes de iniciar o executável. O agente continua restrito a `127.0.0.1`; não habilite acesso remoto sem uma camada de pareamento e autenticação segura.

## Rotas

- `GET /` — painel web local; exige token para executar ações.
- `GET /status` — estado básico, sem dados da tela.
- `GET /screen` — captura da tela; exige cabeçalho `X-Jarvis-Token`.
- `POST /click` — clique em coordenadas; exige token.
- `POST /list-dir` — lista pastas/arquivos dentro da pasta do usuário, sem retornar conteúdo e bloqueando saída dessa pasta.
- `POST /open-item` — abre pastas e formatos de documento/imagem/áudio/vídeo permitidos; bloqueia executáveis, scripts e caminhos externos.
- `POST /open-url` — abre URLs HTTP/HTTPS no navegador padrão; outros esquemas são recusados.
- `POST /open-app` — abre somente Bloco de Notas, Calculadora ou Explorador de Arquivos por lista permitida; não usa shell.
- `POST /scroll` — rolagem vertical limitada; exige token.
- `POST /move` — mover ponteiro; exige token.
- `POST /type` — digitar texto; exige token.
- `POST /hotkey` — atalhos permitidos; exige token.

Exemplo de chamada autenticada:

```powershell
$headers = @{ "X-Jarvis-Token" = $env:JARVIS_CONTROL_TOKEN }
Invoke-RestMethod http://127.0.0.1:8765/status
Invoke-RestMethod -Method Post -Uri http://127.0.0.1:8765/click -Headers $headers -ContentType "application/json" -Body '{"x":500,"y":300,"button":"left"}'
```

## Limitações e segurança

Este é um primeiro agente local, não o JARVIS completo. Ainda não há interpretação visual por IA, integração por voz, descoberta semântica de botões, execução de fluxos no PowerPoint, pareamento com Android ou instalador. As ações não são executadas automaticamente sem chamadas autenticadas. O serviço não aceita comandos de shell nem fica acessível pela rede local. Não use durante tarefas críticas; confirme visualmente ações sensíveis.

## Estado de validação

No commit `ea7e2d06c103db2b2ffdc37208c154e187c321d6`, o runner Windows do GitHub Actions compilou os fontes e executou os testes automatizados da API com sucesso. O workflow também executa o empacotamento PyInstaller e publica o executável como artefato; essa etapa precisa passar antes de considerar o instalador pronto. Ainda é necessário validar interação real com tela, mouse e teclado em uma máquina Windows física.
