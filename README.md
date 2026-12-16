# JARVIS

Assistente pessoal inteligente com foco em voz, visão computacional e navegação contextual.

> **Estado do projeto:** fundação documental e arquitetura inicial. Recursos de câmera, navegação, trânsito e voz ainda não estão implementados nem validados em dispositivo.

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

## Começar

Consulte:
- [Requisitos](docs/REQUIREMENTS.md)
- [Arquitetura](docs/ARCHITECTURE.md)
- [Segurança e privacidade](docs/SECURITY.md)
- [Plano de desenvolvimento](docs/ROADMAP.md)
- [Decisões técnicas](docs/DECISIONS.md)

## Licença

Ainda não definida. Não reutilize código de terceiros sem verificar licença, atribuições e compatibilidade.
