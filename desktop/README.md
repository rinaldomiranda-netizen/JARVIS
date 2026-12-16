# JARVIS Desktop Control — protótipo inicial

Este módulo inicia a implementação real do controle do computador Windows.

## O que já está implementado no código

- API local para consultar o estado do agente.
- Captura da tela principal em JPEG.
- Clique esquerdo/direito/meio com validação de coordenadas.
- Digitação de texto.
- Atalhos de teclado por lista permitida.
- Movimento do ponteiro.
- Autenticação por token e limite de escuta em `127.0.0.1` (não expõe controle pela rede).
- Failsafe do PyAutoGUI: mover o ponteiro ao canto superior esquerdo interrompe ações PyAutoGUI.

## Instalação no Windows

Requer Python 3.11 ou superior.

```powershell
cd desktop/agent
py -m venv .venv
.\.venv\Scripts\Activate.ps1
pip install -r requirements.txt
$env:JARVIS_CONTROL_TOKEN = "defina-um-token-local-forte"
py main.py
```

A API ficará em `http://127.0.0.1:8765`. O token deve ser mantido apenas na máquina do proprietário.

## Rotas

- `GET /status` — estado básico, sem dados da tela.
- `GET /screen` — captura da tela; exige cabeçalho `X-Jarvis-Token`.
- `POST /click` — clique em coordenadas; exige token.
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

Este é um primeiro agente local, não o JARVIS completo. Ainda não há interpretação visual por IA, interface de controle, integração por voz, descoberta semântica de botões, execução de fluxos no PowerPoint, pareamento com Android ou instalador. As ações não são executadas automaticamente sem chamadas autenticadas. O serviço não aceita comandos de shell nem fica acessível pela rede local. Não use durante tarefas críticas; confirme visualmente ações sensíveis.

## Estado de validação

Código adicionado ao repositório; ainda precisa de instalação e teste em uma máquina Windows real antes de ser considerado funcional/concluído.
