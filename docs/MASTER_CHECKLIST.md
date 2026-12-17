# JARVIS — Checklist Mestre

Este documento é a fonte única de acompanhamento. Um item só passa para concluído quando houver implementação e evidência de teste. Telas ou documentação, isoladamente, não contam como funcionalidade concluída.

## 1. Fundação e independência
- [x] Repositório privado próprio: rinaldomiranda-netizen/JARVIS.
- [x] Projeto separado de Alpha, Mensageiro, RMD e demais sistemas.
- [x] Requisitos, arquitetura, segurança, decisões e roadmap documentados.
- [x] Estrutura inicial Android nativa em Kotlin/Jetpack Compose criada.
- [x] Gradle Wrapper oficial adicionado (`android/gradlew`, Gradle 9.6.0, validado pelo `gradle/actions/setup-gradle` no CI). Evidência: execução [`49935333970`](https://github.com/rinaldomiranda-netizen/JARVIS/actions/runs/49935333970), commit `896fd79`.
- [x] Build Android debug compilado com sucesso no GitHub Actions (`assembleDebug`); versão HUD do commit `d52bb0ebe779b98ddc78624469b860078e1a0a72`, execução `49899455806`; artefato `jarvis-android-debug` baixado e validado como APK íntegro.
- [x] Testes unitários Android executados com sucesso no GitHub Actions (`testDebugUnitTest`), commit `d52bb0ebe779b98ddc78624469b860078e1a0a72`, execução `49899455717`.
- [x] Workflows CI de build/test criados em `.github/workflows/android.yml` e `.github/workflows/jarvis-validation.yml` (Android + Windows).
- [x] CI aprovada na versão HUD: build Android, testes unitários e workflow combinado Windows/Android verdes (`49899455806` e `49899455717`). Empacotamento PyInstaller e upload do executável Windows também concluídos.
- [ ] Política de licença definida após auditoria das dependências e referências open source.

## 2. Aplicativo Android
- [x] Tela inicial funcional da versão-base.
- [x] Ação real de iniciar/encerrar sessão local.
- [x] Solicitação explícita de permissões de câmera, microfone e localização.
- [x] Diagnóstico visual do estado das permissões.
- [ ] Teste em aparelho Android real.
- [ ] Tratamento completo de negação permanente e retorno às configurações.
- [ ] Acessibilidade, escala de texto e operação hands-free validadas.

## 3. Voz e conversa

**Evidência parcial adicional:** parser pt-BR expandido para abrir Configurações, Mapas, navegador e calculadora por intents fixas; normalização de acentos incluindo cedilha; testes unitários adicionados para os comandos (`00f7a02`, `f143b9a`, `b7e37b7`, `59c9725`, `003ae33`, `5a5a5b`). O retorno ao app atualiza permissões e estado da acessibilidade (`dc90424`) e apresenta atalho para Configurações do aplicativo quando faltam permissões (`db34f98`). Ainda depende de testes acústicos e de execução em aparelho real; não considerar conversa contextual ou controle de voz completos.

**Evidência parcial de implementação:** app Android recebeu acionamento de reconhecimento de fala em português (pt-BR), resposta por TTS e parser de comandos locais para voltar, início, recentes e rolagem; inclui testes unitários escritos para o parser. Ainda não há execução de testes/build nem validação acústica em aparelho; itens permanecem pendentes. Commits: `4f1ec08`, `cb8586b`, `4a887c9`, `ebb559b`, `6f04961`.

- [ ] Reconhecimento de fala.
- [ ] Resposta por voz (TTS).
- [ ] Comandos hands-free com ativação controlada pelo usuário.
- [ ] Conversa contextual.
- [ ] Tratamento de ruído, interrupção, latência e perda de rede.
- [ ] Testes reais em ambiente de uso.

## 4. Câmera e visão computacional

**Evidência parcial de implementação:** prévia ao vivo da câmera traseira via CameraX, exibida somente durante sessão ativa e após permissão explícita; OCR local com ML Kit para leitura de textos visíveis; imagem não é enviada a servidor. Semáforos, faixas e obstáculos continuam pendentes. Ainda sem build ou teste em aparelho; itens permanecem pendentes. Commits: `e969f70`, `bd6eb55`, `17acd8a`.

- [x] Prévia de câmera com CameraX — validada em emulador Android 14 (câmera simulada): a câmera liga, entrega quadros à análise e para de entregar ao desligar (`CameraTest`). Evidência: execução [`49935333970`](https://github.com/rinaldomiranda-netizen/JARVIS/actions/runs/49935333970), commit `896fd79`. Câmera real pendente.
- [ ] Sessão de câmera contínua enquanto o app estiver visível e autorizada.
- [ ] Análise de placas.
- [ ] Detecção/interpretação de semáforos.
- [ ] Detecção/interpretação de faixas e cruzamentos.
- [ ] Identificação de obstáculos visíveis.
- [ ] Integração de visão com rota, GPS e conversa.
- [x] Indicadores claros de câmera ativa e controles de pausa/parada (estado LIGADA/DESLIGADA, botão Desligar, desligamento ao pausar/encerrar a sessão e ao sair do app) — validado em emulador (`CameraTest`). Evidência: execução [`49935333970`](https://github.com/rinaldomiranda-netizen/JARVIS/actions/runs/49935333970), commit `896fd79`.
- [ ] Testes em condições variadas, sem prometer prevenção infalível de acidentes.

## 5. GPS, rotas e trânsito

**Evidência parcial de implementação:** consulta pontual da localização pelo Fused Location Provider após ação do usuário, com permissão, exibição de latitude/longitude, abertura da posição no mapa e envio de destino/rota de carro ao Google Maps usando a posição atual. O cálculo e o trânsito ainda ficam no aplicativo externo; não há navegação interna nem rastreamento contínuo. Ainda sem build/teste em aparelho. Commits: `20f66ec`, `3298d2c`.

- [ ] Localização com consentimento e precisão configurável.
- [ ] Navegação turn-by-turn.
- [ ] Integração com provedor de mapas/rotas.
- [ ] Trânsito em tempo real via provedor externo.
- [ ] Recalcular rota e lidar com perda de GPS/rede.
- [ ] Seta direcional 3D como complemento à orientação.
- [ ] Testes de rota em aparelho real.

## 6. Inteligência contextual
- [ ] Orquestrador combinando voz, visão, GPS, rota e contexto.
- [ ] Priorização de alertas e redução de distrações.
- [ ] Respostas fundamentadas nos dados disponíveis; comunicar incerteza.
- [ ] Memória configurável e controlável pelo usuário.
- [ ] Testes de integração ponta a ponta.

## 7. Segurança e privacidade
- [x] Manifesto inicial sem permissões automáticas em segundo plano.
- [x] Backup Android desativado na base.
- [x] Nenhuma chave ou credencial incluída no código.
- [ ] Armazenamento local protegido para dados sensíveis.
- [ ] Política de retenção e exclusão de dados implementada.
- [ ] Backend opcional com autenticação e regras de acesso, se necessário.
- [ ] Auditoria de tráfego, logs e dependências.
- [ ] Revisão de segurança antes de distribuição.

## 8. Controle operacional de computador e celular
### 8.1 JARVIS Desktop Control
- [ ] Cliente/serviço desktop próprio, separado do app Android.
- [ ] Captura e interpretação da tela do computador sob autorização explícita.
- [ ] Reconhecimento de janelas, programas, textos, menus e elementos visuais.
- [ ] Controle de mouse: mover, clicar, rolar e selecionar.
- [ ] Controle de teclado: digitar, atalhos e comandos.
- [ ] Abrir, alternar e fechar programas e janelas.
- [ ] Operar PowerPoint: abrir apresentações, analisar slides, criar, editar e salvar.
- [ ] Operar Word, Excel, navegador, explorador de arquivos e outros programas compatíveis.
- [ ] Localizar, abrir, organizar e salvar arquivos conforme instrução.
- [ ] Diagnosticar mensagens de erro visíveis e executar correções autorizadas.
- [ ] Confirmar antes de ações sensíveis ou destrutivas (excluir, enviar, publicar, comprar, instalar ou alterar configurações críticas).
- [ ] Indicador visível de compartilhamento/controle ativo e comando imediato para pausar/desconectar.
- [ ] Testes reais em Windows; registrar limitações por sistema operacional e aplicativo.

**Atualização — commit `3b99bb669581b81a910218ad998afa1388eb3ca8` (16/12/2026):** versão Windows ampliada com inicializadores `.cmd`/`.ps1`, token efêmero de 256 bits, endpoints `/session` e `/shutdown`, painel HUD, lista ampliada de aplicativos, controles de mouse/teclado, navegação de arquivos e pacote ZIP contendo executável + dois inicializadores + `LEIA-ME.txt`. A execução `49905648800` terminou com sucesso: 59 testes automatizados informados pelo commit, build PyInstaller, empacotamento, auto-teste do launcher/executável após extrair o ZIP, verificação de que a Execution Policy do PowerShell não foi alterada e captura de prévias desktop/mobile. O pacote foi baixado e conferido: ZIP íntegro, quatro arquivos esperados, executável PE32+ x86-64; SHA-256 do ZIP `4eabdf204a1cf62691a1d8fb902310110d721dcfd379c60508af7524feb3cf56`. O artefato do GitHub expira em 15/01/2027. Ainda não houve teste interativo em computador Windows físico nem assinatura digital; portanto, a validação em ambiente real permanece pendente.

**Evidência parcial de implementação (não equivale a conclusão):** agente Python local com captura de tela, autenticação por token, clique, movimento, digitação, atalhos, rolagem, abertura de três aplicativos Windows permitidos e URLs HTTP/HTTPS; painel web local em `desktop/agent/dashboard.html` com modo clique/mover, atalhos, abertura de aplicativos permitidos e navegação HTTP/HTTPS e listagem de diretórios restrita à pasta do usuário, abertura de documentos comuns por lista de extensões permitidas e bloqueio de executáveis/scripts e caminhos externos. A execução antiga com `startup_failure` pertence ao workflow `BuildFailed`, que está deletado. O workflow `JARVIS validation` foi executado com sucesso no commit `ea7e2d06c103db2b2ffdc37208c154e187c321d6`: compilação Python e testes da API passaram no runner Windows (`49892820488`). No commit `d52bb0ebe779b98ddc78624469b860078e1a0a72`, o workflow `JARVIS validation` também concluiu com sucesso o empacotamento PyInstaller e publicou o artefato `jarvis-desktop-windows` (execução `49899455717`); o ZIP foi baixado e sua integridade verificada localmente. Isso valida compilação, testes automatizados e geração do executável, mas não substitui teste interativo em computador Windows real; itens funcionais continuam pendentes. Commits: `9f8d819`, `4ec7658`, `46b0ea7`, `2e61619`, `a0b444b`, `13b14b1`, `ce92f3f`, `2289013`, `524a186`, `b686010`, `ab979df`, `22f451a`, `d58ac61`, `ade798a`, `eb2dc77`, `f7ccd26`, `bfe58f5`, `cad0f71`, `918f08c`, `49eaec2`, `d209a67`, `fab889b`, `1cfa31f`, `46f45d8`, `3bd652d`, `50d2574`, `2cc59e4`, `c7bcfca`.

### 8.2 JARVIS Mobile Control (Android)

**Atualização — JARVIS Mobile Control 0.2.0 (`896fd79`, 16/12/2026):** etapa Android assumida e revisada a partir de `9eb4dc4`. Funções reais: sessão (iniciar/pausar/retomar/encerrar, apagando leituras da memória), controle flutuante com indicador e botões LER TELA/OCR/VOZ/PAUSAR/ENCERRAR, navegação global, toque por coordenada e por texto, rolagem, digitação protegida, abrir/alternar/identificar apps, leitura de tela pela acessibilidade, OCR local (ML Kit) pela captura da acessibilidade (Android 11+) ou pela captura autorizada (MediaProjection com notificação "Parar captura"), comandos de voz e digitados pelo mesmo executor com resposta TTS pt-BR, câmera CameraX com OCR, GPS com estados reais (sem permissão, desligado, sem sinal, última posição com horário, posição simulada recusada) e rotas (Google Maps, outro app de mapas ou navegador). Testes: unitários (`testDebugUnitTest`) e 17 testes instrumentados no emulador Android 14 (KVM) — `PermissionDeniedTest`, `AccessibilityControlTest` (4), `CameraTest`, `LocationTest` (3), `MainScreenTest` (4, também em tela pequena e tablet), `ScreenCaptureTest`, `VoiceTest` (3). No emulador a posição de teste é injetada no GPS com `adb emu geo fix` pelo pipeline; a câmera é a câmera simulada do emulador; o reconhecimento de fala foi verificado apenas quanto à disponibilidade e abertura/fechamento do microfone, sem áudio real. Evidência: execução [`49935333970`](https://github.com/rinaldomiranda-netizen/JARVIS/actions/runs/49935333970), commit `896fd79`. SHA-256 do APK: `c89f05a4c70e3eaac74b8030e4a5eb77de22b6ca0018f0b24e6fe27fd014fef0`. Pendente: aparelho físico (voz com microfone real, GPS com satélites, câmera real, apps com `FLAG_SECURE`, fabricantes que encerram serviços).

**Evidência parcial adicional (`c8185b8`, `3b12305`, `36154e5`):** durante uma sessão iniciada pelo usuário e com o serviço de acessibilidade manualmente habilitado, o serviço identifica somente o pacote do aplicativo em primeiro plano e mostra seu rótulo no painel. O identificador fica em memória, não é persistido nem enviado; monitoramento é desativado ao encerrar a sessão ou quando o serviço é destruído. Foi acrescentada leitura de texto da tela por etiqueta flutuante de acessibilidade, acionada manualmente pelo usuário, limitada a 160 nós/3.000 caracteres e excluindo nós editáveis/senha e seus descendentes (`2de3548`, `5ad5106`, `95933f0`, `76dc5b6`, `a3527d3`). O resultado é mantido apenas em memória e exibido quando o usuário retorna ao JARVIS. A etiqueta tem ação própria de pausar/encerrar a sessão (`e6ba289`, `032a90e`). A primeira versão do overlay compilou e os testes automatizados Android/Windows passaram no workflow combinado `49904214993`, commit `5ad5106`; as melhorias posteriores de pausa e sincronização da sessão estão aguardando a execução CI mais recente. Ainda não interpreta visualmente ícones/imagens, não executa fluxos contextuais entre aplicativos e depende de validação em aparelho real para confirmar posicionamento e leitura da janela subjacente.
- [ ] Visualização/espelhamento da tela do celular mediante autorização do usuário.
- [x] Interpretar aplicativos, textos, botões e telas exibidas pela árvore de acessibilidade, sem ler senhas nem conteúdo de campos editáveis; imagens sem descrição são apenas contadas — validado em emulador nas Configurações do Android e na tela de teste (`AccessibilityControlTest`). Evidência: execução [`49935333970`](https://github.com/rinaldomiranda-netizen/JARVIS/actions/runs/49935333970), commit `896fd79`. Apps de terceiros em aparelho real pendentes.
- [x] Tocar (coordenada e texto), rolar, digitar no campo selecionado (recusando campo de senha), voltar, início e recentes por `AccessibilityService` — validado em emulador (`AccessibilityControlTest`). Evidência: execução [`49935333970`](https://github.com/rinaldomiranda-netizen/JARVIS/actions/runs/49935333970), commit `896fd79`.
- [x] Abrir apps por nome, alternar para o app anterior e identificar o app em primeiro plano, por voz, texto ou botão — validado em emulador (`AccessibilityControlTest`, `MainScreenTest`). Evidência: execução [`49935333970`](https://github.com/rinaldomiranda-netizen/JARVIS/actions/runs/49935333970), commit `896fd79`.
- [ ] Tratar telas protegidas, permissões especiais e aplicativos que bloqueiam captura/automação.
- [x] Indicador visível de sessão ativa (controle flutuante "CONTROLE ATIVO"), botões flutuantes PAUSAR/RETOMAR/ENCERRAR e registro das ações no app — validado em emulador (`AccessibilityControlTest`). Evidência: execução [`49935333970`](https://github.com/rinaldomiranda-netizen/JARVIS/actions/runs/49935333970), commit `896fd79`.
- [ ] Testes em aparelhos reais e documentação das limitações do Android.

**Evidência parcial de implementação (não equivale a conclusão):** serviço Android `JarvisAccessibilityService` criado com navegação voltar/início/recentes, gesto de toque, rolagem e digitação em campo focado; registro no Manifest e configuração de acessibilidade com ativação manual pelo proprietário. O app agora oferece painel com coordenadas, ações reais ligadas ao serviço e bloqueio das ações até a sessão estar ativa; inclui comandos de voz básicos. Ainda sem build/teste em aparelho; todos os itens continuam pendentes. Commits: `bf197cd`, `9c215e2`, `2eb7945`, `7db8575`, `cb770b4`, `dd540f9`, `3420555`, `ebb559b`, `6f04961`.

### 8.3 Integração e segurança do controle
- [ ] Comandos de voz para controlar computador e celular.
- [ ] Contexto compartilhado entre tela, aplicativo ativo e pedido do usuário.
- [ ] Pareamento seguro dos dispositivos, autenticação e revogação de acesso.
- [ ] Acesso somente durante sessão autorizada; sem vigilância secreta ou controle oculto.
- [ ] Confirmação humana para ações de alto impacto e possibilidade de cancelar a execução.
- [ ] Logs transparentes e configuráveis, sem armazenar conteúdo de tela desnecessariamente.

### 8.4 iOS
- [ ] Avaliar e implementar funções compatíveis com as APIs e restrições do iOS.
- [ ] Documentar claramente funções que o iOS não permite controlar ou automatizar.

## 9. Distribuição
- [x] APK debug gerado e instalado/testado em Android — emulador Android 14 (API 34) no GitHub Actions, formatos telefone, tela pequena e tablet. Evidência: execução [`49935333970`](https://github.com/rinaldomiranda-netizen/JARVIS/actions/runs/49935333970), commit `896fd79`. Teste em aparelho físico pendente (item 2).
- [ ] APK release assinado com chave protegida pelo proprietário.
- [x] Link de download Android publicado como artefato Actions `jarvis-android-debug` (APK + SHA-256). Evidência: execução [`49935333970`](https://github.com/rinaldomiranda-netizen/JARVIS/actions/runs/49935333970), commit `896fd79`. Artefato expira em 30 dias.
- [ ] Aplicativo para computador testado em Windows físico (executável e auto-teste CI gerados com sucesso; teste de uso real pendente).
- [x] Pacote Windows ZIP publicado como artefato Actions `jarvis-desktop-windows`, execução `49905648800`, commit `3b99bb669581b81a910218ad998afa1388eb3ca8`; link de download disponibilizado para o usuário.
- [x] Instruções iniciais de instalação e uso incluídas em `LEIA-ME.txt` no pacote Windows.

## 10. Referências open source para auditoria
- [ ] Auditar `tbckdev/PersonalJarvis` (orquestração, voz, memória e plugins).
- [ ] Auditar `RustamovAkrom/Jarvis` (referência de arquitetura desktop).
- [ ] Auditar `Chivaspro/JARVIS2-OS` (visão, voz e automação; licença não comercial exige cuidado).
- [ ] Auditar `isair/jarvis` (arquitetura local-first e privacidade; confirmar licença).
- [ ] Auditar `dmrr35/Open.Jarvis` (segurança e automação desktop).
- [ ] Auditar `jgm-source/jarvis-opensource` (fork em português; licença não comercial exige cuidado).
- [ ] Auditar `matheusmoreira88/jarvis-ai` (português, voz/visão e armazenamento local).
- [ ] Auditar `bertrandmbanwi/Jarvis`.
- [ ] Auditar `134ertel/jarvis`.
- [ ] Confirmar licenças, atividade, dependências e segurança antes de copiar ou distribuir.
- [ ] Não incorporar código CC BY-NC em produto comercial sem autorização.

## Regras de conclusão
1. Não marcar como concluído com base apenas em documentação ou interface.
2. Registrar commit, teste e resultado quando uma etapa for concluída.
3. Manter pendências nesta lista até haver evidência objetiva.
4. Não publicar APK/instalador sem compilação e teste verificáveis.
5. Não solicitar credenciais no chat; usar fluxo seguro do próprio provedor quando necessário.
