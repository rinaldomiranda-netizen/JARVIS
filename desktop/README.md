# JARVIS Desktop Control (Windows)

Agente local que permite controlar o computador Windows por um painel no navegador, com autenticação por token e sem acesso pela rede.

## Instalar e usar (pacote pronto)

1. Baixe o artefato **`jarvis-desktop-windows`** da execução mais recente do workflow **JARVIS validation** (aba *Actions* do repositório). O arquivo baixado é o ZIP do pacote.
2. Extraia todos os arquivos para uma pasta fixa (por exemplo, `Documentos\JARVIS`).
3. Clique duas vezes em **`Iniciar-JARVIS.cmd`**.
4. A janela do JARVIS mostra o **token desta execução** e o painel abre sozinho no navegador.
5. Cole o token em *Acesso protegido* e clique em **Conectar sessão**.

Na janela do JARVIS: **A** reabre o painel, **T** mostra o token de novo e **Q** encerra o JARVIS com segurança.

Conteúdo do pacote:

| Arquivo | Função |
|---|---|
| `JARVIS-Desktop.exe` | Agente empacotado com PyInstaller (não precisa de Python instalado). |
| `Iniciar-JARVIS.cmd` | Inicia com dois cliques. Usa `-ExecutionPolicy Bypass` só nesta execução do PowerShell. |
| `Iniciar-JARVIS.ps1` | Gera o token, inicia o agente, espera ficar pronto, confirma a autenticação, abre o painel e encerra com segurança. |
| `LEIA-ME.txt` | Instruções de instalação e uso em português. |

## Inicializador (`Iniciar-JARVIS.cmd` / `.ps1`)

- Localiza `JARVIS-Desktop.exe` na própria pasta.
- Gera um token de **256 bits** com o gerador criptográfico do Windows (`RandomNumberGenerator`), exibido como 64 caracteres hexadecimais.
- Entrega o token **somente no bloco de ambiente do processo do JARVIS** (`ProcessStartInfo.EnvironmentVariables`). Ele não é gravado em arquivo, no executável nem nas variáveis do usuário/máquina, e nem fica no ambiente do próprio inicializador.
- Se a porta 8765 estiver ocupada, usa a próxima livre (até 8789).
- Aguarda `GET /status`, confirma o token com `GET /session` e abre `http://127.0.0.1:<porta>/` no navegador padrão. O token **não** vai na URL.
- Ao pressionar **Q** (ou ao desligar pelo painel), chama `POST /shutdown`, espera o encerramento e, se necessário, encerra a árvore de processos. Depois descarta o token e limpa as variáveis.
- `Ctrl+C` não derruba o JARVIS por engano (é usado para copiar o token); a janela avisa para usar **Q**.
- Não altera a política de execução do PowerShell de forma permanente.
- Parâmetros: `-SemNavegador` (não abre o navegador), `-Porta <n>` (porta preferida) e `-AutoTeste` (verificação automática usada na CI; não exibe o token).

## Painel (`dashboard.html`)

- Visual tecnológico do JARVIS, com temas **Escuro** (padrão), **Médio** e **Claro** e nome da empresa no cabeçalho (seção *Aparência*; só essas preferências ficam salvas no navegador).
- Indicadores de **serviço** (online/offline, verificado a cada 5 s), **autenticação** e **failsafe**.
- Token mantido apenas na memória da aba; nunca vai para `localStorage`, `sessionStorage` ou cookies.
- Captura de tela **somente sob solicitação** (opção de recapturar após cada ação).
- Mouse: clique, duplo clique, clique direito e mover ponteiro clicando na imagem ou por coordenadas X/Y.
- Teclado: digitação de texto com acentos e `ç`, teclas de navegação e atalhos da lista permitida.
- Rolagem com intensidade ajustável.
- Abertura de programas permitidos: Bloco de Notas, Calculadora, Explorador, Paint, Word, Excel e PowerPoint.
- Navegação pela pasta do usuário (entrar em pastas, pasta acima, abrir no Explorador) e abertura de documentos permitidos; tipos bloqueados aparecem desabilitados.
- Abertura de endereços http/https no navegador padrão.
- Registro das ações da sessão.
- **Encerrar sessão** (apaga o token da página) e **Desligar JARVIS** (desliga o agente).

## Rotas da API

Todas, exceto `/` e `/status`, exigem o cabeçalho `X-Jarvis-Token`.

- `GET /` — painel (com cabeçalhos de segurança: CSP, `X-Frame-Options: DENY`, `no-store`).
- `GET /status` — estado básico, sem dados da tela e sem o token.
- `GET /session` — confirma o token e informa o tamanho da tela e as listas permitidas.
- `GET /screen` — captura da tela principal em JPEG.
- `POST /click` — clique (`button`: left/right/middle; `clicks`: 1 ou 2).
- `POST /move` — mover ponteiro.
- `POST /type` — digitar texto (Unicode via `SendInput` no Windows).
- `POST /hotkey` — atalhos da lista permitida.
- `POST /scroll` — rolagem vertical limitada (−20 a 20).
- `POST /open-app` — programas da lista permitida (sem shell).
- `POST /open-url` — somente http/https.
- `POST /list-dir` — lista até 200 itens dentro da pasta do usuário, sem ler conteúdo.
- `POST /open-item` — abre pastas e documentos permitidos dentro da pasta do usuário.
- `POST /shutdown` — desliga o agente.

## Segurança

- Servidor vinculado somente a `127.0.0.1`; requisições com outro `Host` são recusadas (proteção contra *DNS rebinding*).
- Autenticação por token em todas as ações, comparação em tempo constante (`secrets.compare_digest`).
- O agente não inicia sem token.
- Listas permitidas de programas, teclas e extensões de arquivo.
- Bloqueio de caminhos fora da pasta do usuário (inclusive `..`, caminhos absolutos e links que apontem para fora).
- Executáveis, scripts e atalhos (`.exe`, `.bat`, `.cmd`, `.ps1`, `.vbs`, `.js`, `.lnk`, `.msi` etc.) não podem ser abertos.
- Nenhuma rota executa comandos de terminal.
- Failsafe do PyAutoGUI: levar o ponteiro ao canto superior esquerdo interrompe as ações (também verificado a cada caractere digitado).
- Sem acesso remoto pela rede local nesta etapa.

## Executar pelo código-fonte (desenvolvimento)

Requer Python 3.11 ou superior.

```powershell
cd desktop/agent
py -m venv .venv
.\.venv\Scripts\Activate.ps1
pip install -r requirements.txt
python -m pytest -q
pyinstaller --noconfirm --clean --onefile --name JARVIS-Desktop --add-data "dashboard.html;." --collect-submodules uvicorn main.py
```

Para testar o pacote, copie `dist\JARVIS-Desktop.exe` para a pasta `desktop/agent` (ao lado do `Iniciar-JARVIS.cmd`) e execute o `.cmd`.

## Validação automática (GitHub Actions)

O job **Windows desktop agent tests** do workflow `JARVIS validation`:

1. compila os fontes Python;
2. executa os testes automatizados da API (autenticação válida e inválida, bloqueio de caminhos externos, listas permitidas, failsafe, desligamento);
3. gera `JARVIS-Desktop.exe` com PyInstaller;
4. monta e compacta o pacote, extrai o ZIP e confere o conteúdo;
5. roda `Iniciar-JARVIS.cmd -AutoTeste -SemNavegador` a partir do ZIP extraído (inicia o executável real, testa token correto/errado, bloqueios e desligamento seguro);
6. confirma que a política de execução do PowerShell não mudou;
7. gera prévias do painel (`jarvis-desktop-dashboard-preview`) e publica o pacote como artefato `jarvis-desktop-windows`.

## Limitações conhecidas

- Ainda não houve teste físico em um computador Windows com uso interativo (tela, mouse e teclado reais); a CI roda em máquina virtual sem usuário.
- O executável não tem assinatura digital; o SmartScreen ou o antivírus podem exibir aviso na primeira execução.
- Política de grupo que proíba scripts do PowerShell impede o inicializador.
- Captura apenas o monitor principal.
- Sem interpretação visual por IA, comandos de voz, pareamento com o Android ou instalador com atalho no menu Iniciar.
- O artefato do GitHub Actions expira em 30 dias e exige login no GitHub para baixar.
