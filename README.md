# JARVIS

Assistente pessoal inteligente com foco em voz, visão computacional e navegação contextual.

> **Estado do projeto (dezembro de 2026):**
> - **Computador (Windows):** agente local com tela futurista, voz em português do Brasil, palavra de ativação "Jarvis", cérebro com IA (Gemini) e área Desenvolvedor RMD. Testes automáticos no GitHub Actions.
> - **Celular (Android):** o APK é gerado e testado no GitHub Actions (emulador). Menu vertical, conversa com o JARVIS, escuta contínua com "Jarvis", vozes masculinas, controle do celular por acessibilidade, leitura da tela, câmera, GPS e rotas, Ajustes e Desenvolvedor RMD.
> - **Ainda não validado em aparelho real:** o teste no realme C55 e no Windows do proprietário depende de ele autorizar (depuração USB no celular).
> - **Atualização automática:** pronta no computador e no celular; precisa do segredo `JARVIS_RELEASE_SENHA` e de um local público só para os instaladores (veja abaixo).

## Objetivos

- Aplicativo Android nativo em Kotlin como primeira plataforma.
- Assistente por voz com comandos mãos-livres.
- Câmera ativa durante sessões de uso autorizadas para interpretar elementos visíveis da via.
- Integração de localização, rotas e dados de trânsito de provedores apropriados.
- Orientação contextual por áudio e elementos visuais discretos.
- Arquitetura preparada para futura expansão ao iOS.
- Privacidade, segurança, transparência e testes reais como requisitos centrais.

## Princípios

1. **Segurança em primeiro lugar:** não apresentar o JARVIS como sistema anticolisão ou substituto da atenção do condutor.
2. **Não inventar:** distinguir dados detectados, dados fornecidos por serviços externos e inferências incertas.
3. **Permissão explícita:** câmera, microfone e localização só funcionam com as permissões e condições exigidas pela plataforma.
4. **Privacidade por padrão:** minimizar coleta, retenção e compartilhamento de dados.
5. **Funcionalidade verificável:** controles da interface devem executar ações reais e ter estados de erro/sucesso.
6. **Independência:** este repositório é exclusivo do JARVIS e não deve compartilhar código, segredos ou banco de dados com outros projetos.

## Módulos planejados

- Mobile App (Android/Kotlin)
- Voice Engine
- Vision Engine
- Location & Navigation
- Traffic Intelligence
- Context Engine
- Safety & Privacy Layer

## Estrutura prevista

```
JARVIS/
├── android/                 # Aplicativo Android nativo
├── docs/                    # Arquitetura, requisitos e decisões
├── backend/                 # Serviços próprios, se necessários
├── research/                # Avaliação de bibliotecas e provedores
├── .github/workflows/       # Automação de qualidade
└── README.md
```

## Baixar o código-fonte

- [Abrir repositório privado no GitHub](https://github.com/rinaldomiranda-netizen/JARVIS)
- [Baixar código-fonte ZIP](https://github.com/rinaldomiranda-netizen/JARVIS/archive/refs/heads/main.zip)

O ZIP contém o código-fonte, não um aplicativo instalável.

## Instaladores e atualização automática

- O workflow **Publicar versão do JARVIS** (`.github/workflows/release.yml`) gera o pacote do Windows e o APK **assinado com a chave fixa de release**, calcula o SHA-256 e escreve `versao.json`.
- A chave de assinatura fica cifrada em `android/release/jarvis-release.jks.enc`; só abre com o segredo `JARVIS_RELEASE_SENHA` do GitHub. Nunca há senha ou chave no código.
- Os aparelhos baixam `versao.json` e os instaladores de um repositório público separado, só de atualizações (`JARVIS-atualizacoes`). O código continua privado.
- Computador: ao abrir, o JARVIS confere a versão, baixa, confere o SHA-256, troca os arquivos e reinicia ("Atualizando…").
- Celular: ao abrir, o JARVIS confere a versão, baixa, confere o SHA-256 e chama o instalador do Android, que pede um toque em **Atualizar**.

## Chave do Gemini (inteligência)

A chave é digitada somente na área **Desenvolvedor RMD** (computador ou celular) e fica guardada com a proteção do sistema (Windows DPAPI; Android Keystore). Nunca vai para o código, para o repositório nem aparece na tela.

1. Abra aistudio.google.com e entre com a sua conta Google.
2. Clique em **Get API key** e depois em **Create API key**.
3. Copie a chave e cole no campo **Chave do Gemini** do Desenvolvedor RMD. Toque em **Guardar** e depois em **Testar**.

Sem internet ou sem chave, o JARVIS continua com os comandos fixos e avisa com clareza que a inteligência está indisponível (não responde "comando desconhecido" para uma pergunta comum).

A chave do Gemini e a senha da assinatura do APK (`JARVIS_RELEASE_SENHA`) são coisas diferentes e nunca se misturam.

### Voz do JARVIS no celular

- Voz padrão: **Gemini · Charon** (masculina, grave), modelo `gemini-3.8-flash-tts`. Outras vozes masculinas podem ser escolhidas em **Ajustes**, e a escolha fica guardada.
- Se a voz do Gemini falhar (sem chave, sem internet, erro do Google), o JARVIS **não troca escondido** para a voz do Android: mostra o aviso na conversa e o motivo técnico na tela **Diagnóstico**.
- A voz do Android só entra como reserva se você ligar **Usar a voz do Android como reserva** em Ajustes.

### Tela Diagnóstico (celular)

Menu → **Diagnóstico**: mostra se a inteligência está configurada, se o cofre abre a chave (sem mostrar a chave), a conexão com o Gemini, o modelo de conversa, o modelo de voz, a voz escolhida, o microfone e o reconhecimento de fala, a síntese de voz e o último erro técnico. Tem botões para testar a conversa, a memória da conversa e a voz.

### Bipe do microfone na escuta do "Jarvis" (celular)

O Android toca um bipe cada vez que abre e fecha o microfone. Na escuta contínua o JARVIS abafa por instantes os sons do sistema, de notificação e de mídia só nesses momentos, e devolve o volume logo depois. Se houver música ou vídeo tocando, a mídia não é abafada. Se o app fechar no meio, o som volta na próxima abertura.

### Gemini no computador

A chave do computador é separada da do celular. Na tela principal, clique no botão **DESENVOLVEDOR RMD** (alto, à direita) › senha do desenvolvedor › **ENTRAR** › campo **Chave do Gemini** › **GUARDAR CHAVE** › **TESTAR**. O mesmo acesso continua também em **Ajustes**. Com a chave guardada, a voz **Automática** passa a ser a Charon do Gemini, e as outras vozes do Gemini ficam liberadas na hora em **Ajustes › Voz do JARVIS**. Se a voz do Gemini falhar, o motivo aparece em vermelho em Alertas e o JARVIS fala com a voz do Windows até ela voltar. O teste mostra o modelo usado e, se falhar, o motivo técnico (sem mostrar a chave). O modelo padrão agora é o Gemini 3.8 Flash; quem tinha o antigo "gemini-flash-latest" salvo passa para ele sozinho.

### Teste real com o Gemini no GitHub (opcional)

Se existir o segredo `GEMINI_TESTE_CHAVE` no repositório, o workflow **Android build and tests** conversa de verdade com o Gemini (pergunta geral, memória, pedido de abrir app) e grava a voz Charon em `jarvis-voz-charon-teste`. Sem o segredo, esse teste é pulado.

## Senha do Desenvolvedor RMD

A senha inicial é a padrão da RMD e deve ser trocada no primeiro acesso, na própria área Desenvolvedor RMD.

No computador, os campos de senha e de chave não são guardados nem preenchidos pelo navegador (desde a 0.4.5), e se a sessão do Desenvolvedor acabar a área volta sozinha para o campo da senha, com o aviso escrito logo abaixo.

### Memória do JARVIS

Desde a 0.4.6, no computador e no celular, o JARVIS guarda lembranças e a conversa recente no próprio aparelho, cifradas (proteção do Windows no computador, cofre do Android no celular), e elas continuam depois de fechar o JARVIS. Para guardar: "Jarvis, lembre que…". Para tirar: "Jarvis, esqueça…". A lista, o botão de esquecer cada uma e o de apagar tudo ficam em **Ajustes › Memória do JARVIS**. Senhas, chaves e números de documento nunca são guardados. As lembranças do computador e do celular são separadas.

### Conversa contínua no computador

Desde a 0.4.5, enquanto o JARVIS fala, o reconhecimento de voz pausa e volta sozinho quando ele termina; então há 20 segundos para a próxima pergunta sem precisar dizer "Jarvis" de novo. Falas longas são ditas em frases curtas, e um vigia solta o microfone mesmo se o navegador não avisar o fim da fala.

## Começar

Consulte:
- [Requisitos](docs/REQUIREMENTS.md)
- [Arquitetura](docs/ARCHITECTURE.md)
- [Segurança e privacidade](docs/SECURITY.md)
- [Plano de desenvolvimento](docs/ROADMAP.md)
- [Checklist mestre de todas as funcionalidades](docs/MASTER_CHECKLIST.md)
- [Decisões técnicas](docs/DECISIONS.md)

## Licença

Ainda não definida. Não reutilize código de terceiros sem verificar licença, atribuições e compatibilidade.

Desde a 0.4.7, no computador e no celular, o JARVIS usa a Pesquisa Google dentro do Gemini para responder o que muda (clima, notícias, cotações, jogos, preços, horários), pensa mais nas perguntas que pedem explicação ou conta, lembra até 20 falas da conversa e usa Aracaju (SE) como cidade padrão. Se a pesquisa for recusada, ele tenta de novo sem ela, sem deixar o usuário sem resposta.

### Celular conectado ao computador (0.5.0)
No computador: botão **CELULAR** no anel do JARVIS › **CONECTAR CELULAR (QR CODE)** (ou diga “celular”). No celular: **Menu › Computador › LER QR CODE DO COMPUTADOR**. Depois disso o celular, em casa ou fora de casa, pode ver a tela do computador ao vivo, tocar (clique, duplo, direito), rolar, digitar, usar atalhos, mandar ordens ("Jarvis, no computador abre o RMD Móveis") e receber avisos do computador como notificação.
Segurança: a chave do pareamento (256 bits) vai só pelo QR Code e fica no cofre do Windows e do Android. O caminho é um túnel HTTPS gratuito da Cloudflare (cloudflared, baixado na primeira vez); o endereço do túnel é publicado cifrado (AES-256-GCM) num canal aleatório do ntfy.sh. Cada pedido é assinado (HMAC-SHA256 com hora e número único; vale 2 minutos e não pode ser repetido). DESCONECTAR CELULAR no computador apaga a chave na hora. Outros programas do computador podem mandar avisos ao celular pela rota local `POST /ponte/aviso`.

### Despertadores e lembretes (0.5.1)
Fale normalmente: “Jarvis, me acorda amanhã às 6h30”, “me lembra daqui a 20 minutos de tirar o bolo”, “todo dia às 8 me lembra do remédio”.
- **Celular:** despertador vai direto para o app Relógio do Android (alarme normal, toca com o JARVIS fechado). Lembretes usam o alarme exato do próprio JARVIS: notificação com som, o JARVIS fala o lembrete e remarca os que se repetem; depois de religar o celular tudo é remarcado. Lista e cancelamento em Ajustes › Despertadores e lembretes.
- **Computador:** na hora toca o alarme do Windows, aparece a notificação do Windows, a tela do JARVIS fala o lembrete e mostra PARAR, e o celular conectado recebe o aviso. Lista e cancelamento em SESSÃO › LEMBRETES E DESPERTADORES. Se o computador estiver dormindo, avisa assim que acordar (até 12 h).
