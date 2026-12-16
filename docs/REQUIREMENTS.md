# Requisitos do JARVIS

## Escopo da primeira plataforma

Android nativo, Kotlin e Jetpack Compose. A arquitetura deve permitir que serviços de domínio sejam testados sem depender da interface.

## Funcionalidades-alvo

### Assistente de voz
- Ativação por ação explícita do usuário na primeira versão.
- Reconhecimento de fala e síntese de voz com indicação clara de quando microfone está ativo.
- Comandos essenciais sem exigir interação visual contínua.
- Tratamento de ruído, falha de rede, ausência de permissão e baixa confiança.

### Visão computacional
- Captura da câmera somente em sessão autorizada e visível/compatível com as regras do Android.
- Identificação experimental de placas, semáforos, faixas, cruzamentos e obstáculos visíveis.
- Exibir nível de confiança e não transformar detecção incerta em instrução categórica.
- Não prometer operação com câmera em segundo plano ou tela bloqueada sem validação específica da versão Android e das políticas de foreground service.

### Localização e navegação
- Solicitar localização em contexto e explicar seu uso.
- Integrar rotas e instruções turn-by-turn por provedor licenciado.
- Separar orientação de rota de interpretação visual.
- Recalcular rota somente com dados disponíveis e informar falhas.

### Trânsito
- Usar fonte externa de rotas/trânsito com cobertura e termos adequados.
- Não inferir congestionamento em tempo real apenas pela câmera.
- Exibir horário de atualização e indisponibilidade dos dados.

### Interface e acessibilidade
- Interface simples, alto contraste, alvos de toque amplos e leitura por voz.
- Setas/indicação visual 3D como recurso complementar, nunca como única orientação.
- Modo de baixa distração e comandos acessíveis.

## Requisitos não funcionais
- Segurança e privacidade desde a concepção.
- Logs sem conteúdo sensível por padrão.
- Segredos fora do código-fonte.
- Testes unitários, instrumentados e em dispositivos reais.
- Estados explícitos de carregamento, sucesso, erro e permissão negada.
- Consumo de bateria, temperatura e uso de dados medidos em testes.

## Fora do escopo inicial
- Garantia de prevenção de acidentes.
- Controle autônomo do veículo.
- Funcionamento garantido sem internet para trânsito em tempo real.
- Câmera/microfone permanentemente ativos sem indicação e permissão.
