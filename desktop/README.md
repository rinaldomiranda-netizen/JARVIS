# JARVIS Desktop Control (Windows)

Agente local com uma interface imersiva em tela cheia para controlar o computador Windows: núcleo holográfico central, subsistemas, telemetria real, console de comandos e módulos sob demanda. Autenticação por chave de uso único e sem acesso pela rede.

## Instalar e usar (pacote pronto)

1. Baixe o artefato **`jarvis-desktop-windows`** da execução mais recente do workflow **JARVIS validation** (aba *Actions* do repositório). O arquivo baixado é o ZIP do pacote.
2. Extraia todos os arquivos para uma pasta fixa (por exemplo, `Documentos\JARVIS`).
3. Clique duas vezes em **`Iniciar-JARVIS.cmd`**.
4. A janela do JARVIS mostra a **chave desta execução** e a interface abre numa janela própria do Edge (modo aplicativo, sem barra de endereço; se não houver Edge nem Chrome, abre no navegador padrão).
5. Cole a chave em **CHAVE DE ACESSO** e clique em **AUTORIZAR**. A interface entra em tela cheia.

Na janela do JARVIS: **A** reabre a interface, **T** mostra o token de novo e **Q** encerra o JARVIS com segurança.

Conteúdo do pacote:

| Arquivo | Função |
|---|---|
| `JARVIS-Desktop.exe` | Agente empacotado com PyInstaller (não precisa de Python instalado). |
| `Iniciar-JARVIS.cmd` | Inicia com dois cliques. Usa `-ExecutionPolicy Bypass` só nesta execução do PowerShell. |
| `Iniciar-JARVIS.ps1` | Gera o token, inicia o agente, espera ficar pronto, confirma a autenticação, abre a interface em janela própria e encerra com segurança. |
| `LEIA-ME.txt` | Instruções de instalação e uso em português. |

## Inicializador (`Iniciar-JARVIS.cmd` / `.ps1`)

- Localiza `JARVIS-Desktop.exe` na própria pasta.
- Gera um token de **256 bits** com o gerador criptográfico do Windows (`RandomNumberGenerator`), exibido como 64 caracteres hexadecimais.
- Entrega o token **somente no bloco de ambiente do processo do JARVIS** (`ProcessStartInfo.EnvironmentVariables`). Ele não é gravado em arquivo, no executável nem nas variáveis do usuário/máquina, e nem fica no ambiente do próprio inicializador.
- Se a porta 8765 estiver ocupada, usa a próxima livre (até 8789).
- Aguarda `GET /status`, confirma o token com `GET /session` e abre `http://127.0.0.1:<porta>/` em janela de aplicativo do Edge (`--app`), com o Chrome como alternativa e o navegador padrão como último recurso. O token **não** vai na URL.
- Ao pressionar **Q** (ou ao desligar pelo painel), chama `POST /shutdown`, espera o encerramento e, se necessário, encerra a árvore de processos. Depois descarta o token e limpa as variáveis.
- `Ctrl+C` não derruba o JARVIS por engano (é usado para copiar o token); a janela avisa para usar **Q**.
- Não altera a política de execução do PowerShell de forma permanente.
- Parâmetros: `-SemNavegador` (não abre o navegador), `-Porta <n>` (porta preferida) e `-AutoTeste` (verificação automática usada na CI; não exibe o token).

## Interface (`dashboard.html` + `ui/`)

Interface própria, sem bibliotecas de terceiros em JavaScript, servida pelo agente em `/ui/` (sem CDN).

- **Núcleo holográfico central** (SVG + canvas): anéis concêntricos com rotação suave, segmentos de energia ligados ao uso real de CPU, barras radiais que seguem o espectro do microfone, carcaça hexagonal com lâminas, giroscópios em CSS 3D, partículas e ondas de choque a cada ação. Sequência de inicialização que acende as camadas uma a uma e registra verificações reais (canal com o agente, microfone).
- **Estados** visíveis por cor, velocidade e brilho, sempre derivados de fatos reais: `STANDBY`, `LISTENING` (microfone ligado), `THINKING` (consulta ao agente ou interpretação de comando), `SPEAKING` (voz de resposta do Windows, desligada por padrão), `EXECUTING` (ação no computador) e `ALERT` (erro, trava acionada ou agente sem resposta).
- **Painel esquerdo**: subsistemas (Visão e câmera, Voz, Memória, Arquivos, Controle do computador, Conectividade) e radar do canal local com latência real.
- **Painel direito**: telemetria real via `GET /telemetry` (CPU por núcleo, memória, disco, rede, tempo ligado), tarefas em execução, atividade recente, alertas e diagnóstico.
- **Console inferior**: forma de onda do microfone, campo de comando em português e respostas do JARVIS. Funções não conectadas aparecem como indisponíveis: transcrição de voz, IA, câmera e memória. O microfone só desenha a onda; nada é gravado ou enviado.
- **Módulos em órbita** (abrem janelas translúcidas só quando pedidos): Visão (captura sob pedido, clique/duplo/direito/mover na imagem ou por X/Y, recaptura opcional), Controle (digitação com acentos, teclas, atalhos e rolagem), Arquivos (pasta do usuário, documentos permitidos, abrir no Explorador), Programas (lista permitida), Web (endereço ou pesquisa), Sessão (tela cheia, encerrar sessão, desligar com confirmação) e Ajustes (tema escuro/médio/claro, nome da empresa, voz de resposta, animações reduzidas, tela cheia ao autorizar).
- Comandos aceitos no console: digite `ajuda`. Exemplos: `abrir calculadora`, `capturar tela`, `digitar Bom dia`, `pesquisar previsão do tempo`, `abrir youtube.com`, `copiar`, `rolar para baixo 5`, `abrir documentos`. O interpretador é local e por regras (`ui/js/commands.js`), não é IA.
- A chave fica só na memória da página; nunca vai para `localStorage`, `sessionStorage` ou cookies. Apenas as preferências de aparência ficam salvas (`jarvis.display`). O campo da chave não tem exemplo nem valor pré-preenchido.

Organização em componentes (`ui/js/`): `app.js` (ligação e sessão), `api.js` (chamadas autenticadas e tarefas), `state.js` (máquina de estados), `reactor.js` (núcleo), `telemetry.js` (medidores e radar), `voice.js` (microfone e voz), `modules.js` (janelas dos módulos), `commands.js` (interpretador de comandos, com testes em `ui_tests/`).

### Referências e licenças

Inspiração visual estudada, sem cópia de código:

| Projeto | Licença | Uso |
|---|---|---|
| [Dix01/JARVIS](https://github.com/Dix01/JARVIS) | MIT | Só referência de composição (reator, HUD, painéis laterais). Nenhum arquivo copiado. |
| [thefhiter/jarvis](https://github.com/thefhiter/jarvis) | Sem licença publicada (todos os direitos reservados) | Só referência visual (janela sem moldura, reator central). Nenhum código usado. |
| [phillwarren/jarvis-hud](https://github.com/phillwarren/jarvis-hud) | Sem licença publicada (todos os direitos reservados) | Só referência visual (HUD integrado à área de trabalho). Nenhum código usado. |

Fontes incluídas em `ui/fonts/`, todas sob SIL Open Font License 1.1 (textos das licenças junto): Orbitron e Share Tech Mono (arquivos originais, sem modificação, porque têm Nome de Fonte Reservado) e Rajdhani (subconjunto em WOFF2). Nenhuma imagem, som, logotipo ou elemento visual dos filmes foi usado; o desenho do núcleo, das lâminas e dos painéis é original.

## Rotas da API

Todas, exceto `/` e `/status`, exigem o cabeçalho `X-Jarvis-Token`.

- `GET /` — interface (com cabeçalhos de segurança: CSP sem scripts embutidos ou externos, `X-Frame-Options: DENY`, `no-store`).
- `GET /ui/...` — arquivos da interface (CSS, JS, fontes); só extensões conhecidas e só dentro da pasta `ui`.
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
- `GET /telemetry` — leituras reais de CPU, memória, disco, rede e tempo ligado (exige token).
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
node --test ui_tests/commands.test.mjs
pyinstaller --noconfirm --clean --onefile --name JARVIS-Desktop --add-data "dashboard.html;." --add-data "ui;ui" --collect-submodules uvicorn --hidden-import psutil main.py
```

Para testar o pacote, copie `dist\JARVIS-Desktop.exe` para a pasta `desktop/agent` (ao lado do `Iniciar-JARVIS.cmd`) e execute o `.cmd`.

## Validação automática (GitHub Actions)

O job **Windows desktop agent tests** do workflow `JARVIS validation`:

1. compila os fontes Python;
2. executa os testes automatizados da API (autenticação válida e inválida, bloqueio de caminhos externos, listas permitidas, failsafe, desligamento, arquivos da interface, telemetria) e os testes do interpretador de comandos (Node.js);
3. gera `JARVIS-Desktop.exe` com PyInstaller;
4. monta e compacta o pacote, extrai o ZIP e confere o conteúdo;
5. roda `Iniciar-JARVIS.cmd -AutoTeste -SemNavegador` a partir do ZIP extraído (inicia o executável real, testa token correto/errado, bloqueios e desligamento seguro);
6. confirma que a política de execução do PowerShell não mudou;
7. abre a interface real no Edge em 1920×1080 com `tools/capture_preview.py` (Playwright), autoriza a sessão, provoca cada estado com ações reais (o microfone é o de teste do navegador, pois a máquina da CI não tem microfone), abre os módulos e os temas, e publica capturas PNG, um vídeo WebM e um relatório no artefato `jarvis-desktop-dashboard-preview`;
8. publica o pacote como artefato `jarvis-desktop-windows`.

## Limitações conhecidas

- Ainda não houve teste físico em um computador Windows com uso interativo (tela, mouse e teclado reais); a CI roda em máquina virtual sem usuário.
- O executável não tem assinatura digital; o SmartScreen ou o antivírus podem exibir aviso na primeira execução.
- Política de grupo que proíba scripts do PowerShell impede o inicializador.
- Captura apenas o monitor principal.
- Sem transcrição de voz, IA, câmera ou memória: aparecem como indisponíveis na interface. Os comandos são interpretados por regras fixas.
- A interface roda numa janela do Edge em modo aplicativo, não num programa nativo; sem Edge nem Chrome, abre no navegador padrão com barra de endereço.
- Sem pareamento com o Android nem instalador com atalho no menu Iniciar.
- O artefato do GitHub Actions expira em 30 dias e exige login no GitHub para baixar.
