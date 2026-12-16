# Segurança e privacidade

## Regras obrigatórias

- Repositório privado; não publicar dados pessoais, chaves, tokens, certificados ou arquivos de configuração locais.
- Solicitar câmera, microfone e localização apenas quando necessários, com explicação clara.
- Indicador visível enquanto câmera ou microfone estiverem em uso.
- Não gravar nem enviar áudio/vídeo bruto por padrão.
- Criptografar dados sensíveis em repouso e em trânsito quando houver persistência/transmissão.
- Aplicar retenção mínima e permitir apagar dados do usuário.
- Não registrar coordenadas precisas, transcrições ou imagens em logs de produção por padrão.
- Validar dados recebidos de provedores externos.
- Proteger endpoints com autenticação, autorização, limitação de requisições e gestão de segredos.
- Dependências devem ser avaliadas por licença, manutenção, vulnerabilidades e cadeia de fornecimento.

## Segurança na condução

- Não exibir textos longos nem exigir toque durante condução.
- Priorizar mensagens de voz curtas e sinais discretos.
- Não emitir instruções críticas quando a confiança for baixa ou os dados estiverem desatualizados.
- Informar claramente que o sistema é assistivo e pode falhar; o condutor permanece responsável pela condução e deve obedecer à sinalização e às leis.
- Não executar ações no veículo.

## Incidentes

Ao identificar exposição de segredo: revogar/rotacionar a credencial, remover o segredo do histórico quando aplicável, investigar acessos e registrar a correção. Nunca corrigir apenas escondendo o valor na interface.
