# Registro de decisões técnicas

## 2026-12-16 — Plataforma inicial
**Decisão:** Android nativo com Kotlin; Jetpack Compose como opção de UI.

**Motivo:** foco inicial em integração com recursos do Android e validação em dispositivo real.

## 2026-12-16 — Independência
**Decisão:** JARVIS terá repositório, banco, configuração e ciclo de desenvolvimento próprios.

**Motivo:** evitar acoplamento e risco de afetar Alpha, Mensageiro, RMD ou outros projetos.

## 2026-12-16 — Câmera e segurança
**Decisão:** visão contínua apenas durante sessão de uso autorizada e compatível com as restrições da plataforma.

**Motivo:** permissões e limites do Android para câmera/microfone em segundo plano; evitar promessas não verificadas.

## Pendente
- Provedor de navegação e trânsito.
- Estratégia de speech-to-text/text-to-speech.
- Modelos de visão on-device versus serviço remoto.
- Política de retenção e necessidade de backend.
- Licença do projeto.
