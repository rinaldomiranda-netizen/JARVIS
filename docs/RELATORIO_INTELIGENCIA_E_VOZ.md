# Relatório técnico: inteligência e voz do JARVIS no celular

Data: 17/12/2026. Ordem: "Restauração da inteligência real do JARVIS".

## 1. Auditoria

### Histórico Git
- Lidos os 178 commits de todas as branches (`main`, `android-mobile-control`, `desktop-hud-rebuild`, `desktop-windows-launcher`).
- **Não existe versão anterior com inteligência funcional.** A única integração com IA no histórico é a do Gemini feita nesta mesma ordem de trabalho (commits `4b7c40a` no celular e `8b28b8b` no computador). Antes disso o JARVIS só tinha comandos fixos.
- **Não há código de terceiros** copiado de outros repositórios. Nada foi recuperado de projeto de referência.

### Defeitos encontrados no código do celular
1. **`JarvisAssistant.handle()` e `geminiConfigured`**: sem a chave do Gemini, toda frase que não era comando ia para o executor de comandos e recebia "Não reconheci o comando". Com a chave, qualquer frase que tivesse uma palavra de comando em qualquer lugar ("quando vou **voltar** a ver o mar", "o que é a **internet**") virava ação e não chegava ao Gemini.
2. **Resposta do Gemini cortada**: o pedido usava `maxOutputTokens = 400`. Nos modelos Gemini 3.x o raciocínio interno conta dentro desse limite (documentação oficial "Gemini thinking"), então a resposta podia vir vazia ou cortada (`finishReason MAX_TOKENS`). O código transformava resposta vazia em "Pronto, senhor." e JSON cortado em texto falado. Também usava `temperature 0.4`, que a documentação do Gemini 3 desaconselha.
3. **Voz feminina**: `JarvisSpeaker.speak()` trocava **sem avisar** para a voz do Android quando faltava a chave ou quando a voz do Gemini dava erro. Além disso, o pedido de voz usava o formato antigo (`prebuiltVoiceConfig.voiceName`, com a instrução de estilo misturada ao texto). A documentação atual dos modelos `gemini-3.8-*-tts` usa `speechConfig.voiceConfig.voice` e `speech_metadata.style`, e devolve WAV com cabeçalho RIFF (o código tocava como PCM cru).
4. **Modelo padrão não conferido**: `gemini-flash-latest` não aparece na lista oficial atual de modelos. Agora o padrão é `gemini-3.8-flash` (estável, conferido em ai.google.dev).

### Falta da chave explica o problema?
- **Em parte, provavelmente sim.** Se a chave do Gemini não foi colocada em Desenvolvedor RMD, o celular: (a) responde "Não reconheci" para qualquer pergunta; (b) fala com a voz do Android, que costuma ser feminina. Não consigo ver o aparelho, então **não sei** se a chave estava colocada.
- **Mas não explica tudo.** Mesmo com a chave, os defeitos 1, 2 e 3 acima podiam deixar a conversa cortada ou vazia e a voz cair na do Android. Eles foram corrigidos.

## 2. O que mudou (sem mudar o visual, sem retirar funções)

| Arquivo | Mudança |
|---|---|
| `core/IntentRouter.kt` (novo) | Decide: comando claro, conversa com o Gemini, ou "inteligência indisponível" com o motivo. |
| `VoiceCommandParser.kt` | Marca se a frase é um comando claro (curta e começando pelo comando). Mesmas frases e mesma ordem de antes. |
| `JarvisAssistant.kt` | Usa o roteador. Sem chave, pergunta comum recebe aviso claro. Com falha de rede, se a frase também era comando, faz o comando. |
| `core/BrainClient.kt` (novo) | Cliente do Gemini sem Android (testável). Histórico só muda com resposta completa. Em HTTP 400 tenta uma vez o modo simples. Erros com motivo técnico. |
| `core/BrainProtocol.kt` | Modelos conferidos; `maxOutputTokens 4096`, `thinkingLevel low`; situação do aparelho (data, hora, bateria, Android) no pedido; resposta vazia/cortada vira erro; pedido de voz no formato 3.8; leitura de WAV. |
| `core/SecretScrub.kt` (novo) | Tira chaves de qualquer texto de erro antes de mostrar ou registrar. |
| `JarvisBrain.kt` | Usa o `BrainClient`; registra o diagnóstico; teste de memória da conversa; erro próprio quando o cofre não abre a chave. |
| `JarvisVoice.kt` (`JarvisSpeaker`) | Voz principal Gemini · Charon. Falha mostra aviso na conversa e no Diagnóstico. Voz do Android só como reserva ligada pelo usuário. |
| `JarvisSettings.kt` | Opção "Usar a voz do Android como reserva" (desligada). Modelo antigo guardado volta ao padrão. Menu Diagnóstico sempre visível. |
| `DiagnosticScreen.kt`, `JarvisDiagnostics.kt` (novos) | Tela Diagnóstico com os 9 itens pedidos e botões de teste. |
| `SecretStore.kt` | `canOpen()`: confere o cofre sem devolver a chave. |
| `Screens.kt`, `MainActivity.kt` | Uma linha de aviso da voz, a opção de reserva e a entrada Diagnóstico no menu, no estilo que já existia. |

## 3. Testes

### Rodados e aprovados
- **Testes de computador (JVM), 81**, incluindo `BrainClientTest` com servidor falso do Gemini: pergunta geral, conversa com contexto, continuidade (histórico recente), pergunta sobre o aparelho, abrir aplicativo, leitura de tela, localização (e ação desligada bloqueada), falha de rede e recuperação, tempo esgotado, modo simples, sem chave, chave só no cabeçalho, chave recusada sem vazar a chave, voz Charon (WAV), voz sem áudio, modelo inexistente. `RoutingTest`: perguntas gerais vão ao Gemini; comandos claros seguem diretos; palavra de comando no meio vai para a conversa; sem chave, aviso claro.
- **GitHub Actions**: compilação, testes unitários e testes de interface nos emuladores (telefone, tela pequena, tablet), incluindo: sem chave, pergunta comum mostra "Inteligência indisponível"; tela Diagnóstico mostra o estado sem expor a chave; voz principal sem chave avisa e não fala com a voz do Android.

### Não testado (e por quê)
- **Gemini de verdade**: não tenho uma chave do Gemini. O teste `GeminiRealTest` está pronto e roda sozinho no GitHub quando existir o segredo `GEMINI_TESTE_CHAVE`; ele também grava a voz Charon para ser ouvida.
- **Celular físico (item 6 da ordem)**: não há conexão ADB com o aparelho nesta sessão. Não foram verificados no aparelho: microfone, chegada da pergunta ao cérebro, resposta na tela, voz masculina, histórico e ações reais. Não afirmo que funcionam no aparelho.

## 4. Critério de entrega
Pela ordem, um APK novo só deve ser publicado quando a conversa real e a voz masculina forem comprovadas. Isso ainda **não** foi comprovado, então nenhum APK novo foi publicado na atualização automática.
