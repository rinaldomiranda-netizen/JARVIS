# JARVIS Mobile Control — Android

Aplicativo nativo em Kotlin + Jetpack Compose (`br.com.jarvis.assistant`, versão 0.2.0, Android 8.0 ou superior).

## O que o app faz

| Área | Funções reais | Como funciona |
|---|---|---|
| Sessão | Iniciar, pausar, retomar e encerrar | Nenhuma ação de controle roda sem sessão ativa. Encerrar apaga leituras e histórico da memória e desliga câmera, microfone e captura de tela. |
| Controle flutuante | Indicador "CONTROLE ATIVO", LER TELA, OCR, VOZ, PAUSAR/RETOMAR, ENCERRAR | Janela de acessibilidade visível sobre qualquer app enquanto a sessão existe; mostra "MICROFONE" e "TELA COMPARTILHADA" quando esses recursos estão ligados. Pode ser arrastada. |
| Controle do celular | Voltar, início, recentes, alternar app, rolar, tocar por coordenadas, tocar no item pelo texto, digitar no campo selecionado | `AccessibilityService` (ações globais, gestos e ações nos elementos). Cada ação mostra retorno no app, no controle flutuante e no registro de ações. |
| Aplicativos | Abrir por nome (voz, texto ou lista), identificar o app em primeiro plano, alternar para o anterior | Apps com ícone no início do Android. |
| Leitura da tela | Títulos, botões, campos, opções, menus e imagens com descrição | Árvore de acessibilidade. Campos de senha e conteúdo digitado em campos editáveis nunca são lidos. Imagens sem descrição são apenas contadas, não "reconhecidas". |
| OCR da tela | Texto da tela atual | ML Kit embutido no app (sem internet). Usa a captura da acessibilidade (Android 11+) ou a captura autorizada pelo aviso do Android (MediaProjection), com notificação "Parar captura". Nada é salvo em arquivo. |
| Voz | Comandos em português e resposta falada | `SpeechRecognizer` pt-BR do aparelho e `TextToSpeech` pt-BR. Informa quando o comando não foi reconhecido ou quando o aparelho não tem reconhecimento ou voz pt-BR. |
| Câmera | Prévia, contagem de quadros analisados e OCR local | CameraX + ML Kit. Desliga ao tocar em Desligar, ao pausar/encerrar a sessão e ao sair da tela do JARVIS. |
| GPS | Posição atual, última posição conhecida com horário, GPS desligado, sem sinal, permissão negada | Fused Location Provider com retorno ao GPS do Android. Nunca inventa coordenadas. |
| Rotas | Google Maps, outro app de mapas ou navegador | `google.navigation:`, `geo:` e link do Google Maps, nessa ordem. |
| Permissões | Estado de cada permissão, pedido e atalho para as configurações quando negada de vez | Microfone, câmera, localização precisa/aproximada e notificações (Android 13+). |

Exemplos de comandos falados ou digitados: "voltar", "tela inicial", "recentes", "rolar para baixo", "abrir configurações", "abrir WhatsApp", "alternar aplicativo", "qual aplicativo está aberto", "ler a tela", "ler a tela com OCR", "tocar em Enviar", "digitar bom dia", "onde estou", "rota para Farol da Barra", "ligar câmera", "pausar sessão", "encerrar sessão", "ajuda".

## Privacidade e segurança

- O proprietário liga o serviço de acessibilidade manualmente nas configurações do Android e inicia cada sessão.
- Indicador visível e controle flutuante para pausar ou encerrar enquanto a sessão existir.
- Não lê senhas nem o conteúdo de campos editáveis; não digita em campos de senha.
- Sem captura oculta: câmera só com a prévia visível; microfone só durante a escuta de um comando; captura de tela só após o aviso do Android e com notificação para parar.
- Não envia dados para servidores do JARVIS e não usa chaves de API. O reconhecimento de fala usa o serviço instalado no Android, que segue a política do fornecedor desse serviço.
- Backup do Android desativado.

## Compilar

Requisitos: JDK 17 e Android SDK (API 36, Build Tools 36.0.0). O Gradle 9.6.0 é baixado pelo Gradle Wrapper.

```bash
cd android
./gradlew assembleDebug testDebugUnitTest assembleDebugAndroidTest
```

APK gerado: `app/build/outputs/apk/debug/app-debug.apk`. No GitHub Actions, o workflow `Android build and tests` publica o artefato `jarvis-android-debug` (APK + arquivo `.sha256`).

## Testes

- Unitários (`app/src/test`): interpretação dos comandos em português, busca de apps, leitura da árvore da tela (incluindo proteção de senha), rotas e registro de ações.
- Instrumentados (`app/src/androidTest`), rodados em emulador Android 14 no GitHub Actions:
  - `MainScreenTest`: abertura, seções, sessão, comandos digitados e bloqueio sem sessão (também em tela pequena e tablet).
  - `AccessibilityControlTest`: controle flutuante, pausar/retomar/encerrar, início, voltar, recentes, abrir/alternar/identificar apps, leitura de tela, toque por texto e coordenada, digitação, recusa em campo de senha, rolagem e OCR. Usa a tela de teste `FixtureActivity`, que existe somente na versão debug.
  - `ScreenCaptureTest`: aviso do Android, captura ativa, OCR e parada.
  - `CameraTest`: câmera liga, entrega quadros e para ao desligar.
  - `LocationTest`: posição do GPS do emulador, GPS desligado e abertura de rota.
  - `VoiceTest`: bloqueio sem sessão, disponibilidade real de reconhecimento e voz pt-BR, microfone fechado ao cancelar/pausar.
  - `PermissionDeniedTest`: roda primeiro, sem permissões; confere bloqueios e a recusa no pedido do Android.
- `scripts/run-emulator-tests.sh` instala o APK, abre o app, roda os testes e guarda prints, registros e o resumo.
- No emulador, a posição de teste (centro de Salvador) é enviada ao GPS do emulador pelo pipeline com `adb emu geo fix`. O app só lê o que o Android informa.

## O que depende de aparelho físico

- Reconhecimento de fala com microfone real e qualidade da voz pt-BR do aparelho.
- GPS com satélites reais, perda de sinal em ambiente fechado e rotas com Google Maps instalado.
- Câmera real (o emulador usa uma câmera simulada) e OCR de objetos do mundo real.
- Comportamento com apps que bloqueiam captura ou automação (bancos, apps com `FLAG_SECURE`) e com fabricantes que encerram serviços em segundo plano.
- Posição do controle flutuante e leitura de tela em apps de terceiros diversos.

## Limites conhecidos

- O JARVIS não reconhece ícones ou imagens sem descrição de acessibilidade; informa quantos não foram identificados.
- Apps que bloqueiam captura de tela devolvem imagem preta no OCR.
- Não há navegação interna nem trânsito próprio: a rota é aberta no app de mapas.
- Não há conversa contextual; os comandos seguem uma lista fixa em português.
