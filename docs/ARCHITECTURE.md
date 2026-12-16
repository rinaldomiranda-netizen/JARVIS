# Arquitetura inicial

## Visão geral

O aplicativo Android coordena módulos independentes por interfaces. A interface não deve conter regras de negócio de visão, navegação ou segurança.

```
Android App (Kotlin / Compose)
        |
        v
Context Orchestrator
  |       |        |
Voice   Vision   Navigation
  |       |        |
Audio   Camera   Location/Routes
        |
        v
Safety & Privacy Layer
        |
        v
Local Data / Optional Backend
```

## Módulos

- **app:** ciclo de vida, navegação de telas, permissões e composição.
- **core/domain:** modelos, contratos e casos de uso independentes da plataforma.
- **feature/voice:** captura de áudio, speech-to-text e text-to-speech.
- **feature/vision:** captura controlada e análise de frames.
- **feature/navigation:** localização, rota, instruções e estado de navegação.
- **feature/traffic:** adaptadores para provedores externos de trânsito.
- **feature/context:** correlação temporal entre rota, posição, fala e observações visuais.
- **core/safety:** regras de segurança, consentimento, validação e bloqueios.
- **core/data:** persistência mínima e repositórios.

## Fluxo de decisão

1. Receber evento de localização, navegação, voz ou visão.
2. Validar origem, timestamp, permissões e qualidade.
3. Atualizar contexto com dados identificados e sua confiança.
4. Aplicar regras de segurança.
5. Responder somente se houver informação suficiente.
6. Registrar métricas técnicas sem armazenar áudio/vídeo bruto por padrão.

## Integrações externas

Cada fornecedor deve ser encapsulado por uma interface/adaptador. Chaves e tokens ficam em configuração segura, nunca no Git. A escolha do provedor depende de cobertura no Brasil, custos, licenças, latência, limites e política de dados.

## Preparação para iOS

Manter regras de domínio e contratos independentes de Android. Câmera, áudio, localização e navegação terão implementações específicas por plataforma. Não presumir paridade automática de APIs.
