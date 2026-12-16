# Plano de desenvolvimento

## Fase 0 — Fundação
- [x] Criar repositório privado independente.
- [x] Registrar escopo, requisitos, arquitetura e princípios de segurança.
- [ ] Definir licença e política de contribuição.
- [ ] Auditar bibliotecas open source candidatas e suas licenças.

## Fase 1 — Aplicativo Android mínimo
- [ ] Criar projeto Gradle Kotlin/Compose compilável.
- [ ] Tela inicial e navegação funcional.
- [ ] Estados reais de permissões e diagnóstico.
- [ ] Testes unitários e build automatizado.

## Fase 2 — Voz
- [ ] Avaliar STT/TTS e funcionamento offline.
- [ ] Implementar ativação explícita, feedback e cancelamento.
- [ ] Testar ruído, latência e acessibilidade.

## Fase 3 — Localização e navegação
- [ ] Avaliar provedores e custos para o Brasil.
- [ ] Implementar localização com consentimento.
- [ ] Integrar instruções de rota e recálculo.
- [ ] Testar em percurso controlado, com motorista não interagindo com o aparelho.

## Fase 4 — Visão
- [ ] Avaliar modelos e desempenho no dispositivo.
- [ ] Implementar sessão de câmera com permissões e indicadores.
- [ ] Medir FPS, latência, temperatura e bateria.
- [ ] Testar detecções e falsos positivos em ambiente controlado.

## Fase 5 — Contexto e orientação
- [ ] Combinar eventos de voz, visão, GPS e rota.
- [ ] Aplicar regras de confiança e segurança.
- [ ] Implementar orientação visual/3D complementar.
- [ ] Testar cenários de falha e dados contraditórios.

## Fase 6 — Backend e expansão
- [ ] Decidir se backend é realmente necessário.
- [ ] Projetar autenticação, sincronização e retenção mínima.
- [ ] Preparar abstrações para iOS.
- [ ] Auditoria de segurança e testes de campo.

**Critério de conclusão:** cada item só será marcado como concluído após implementação e evidência de teste.
