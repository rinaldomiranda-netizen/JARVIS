// Interpretador de comandos diretos em português.
// Não é inteligência artificial: reconhece frases fixas e as transforma em
// ações que o agente local já permite (mesmas listas de segurança do servidor).

const APPS = [
  [/^(o |a )?(bloco de notas|notepad|bloco)$/, 'notepad', 'Bloco de Notas'],
  [/^(a )?(calculadora|calc)$/, 'calculator', 'Calculadora'],
  [/^(o )?(explorador( de arquivos)?|explorer|gerenciador de arquivos)$/, 'explorer', 'Explorador de Arquivos'],
  [/^(o )?paint$/, 'paint', 'Paint'],
  [/^(o )?word$/, 'word', 'Word'],
  [/^(o )?excel$/, 'excel', 'Excel'],
  [/^(o )?power ?point$/, 'powerpoint', 'PowerPoint'],
];

// Pastas comuns dentro da pasta do usuário (nomes reais no disco do Windows).
const FOLDERS = [
  [/^(meus )?documentos$/, 'Documents', 'Documentos'],
  [/^downloads?$/, 'Downloads', 'Downloads'],
  [/^(a )?[áa]rea de trabalho$|^desktop$/, 'Desktop', 'Área de Trabalho'],
  [/^(minhas )?imagens$|^fotos$/, 'Pictures', 'Imagens'],
  [/^(minhas )?m[úu]sicas$/, 'Music', 'Músicas'],
  [/^(meus )?v[íi]deos$/, 'Videos', 'Vídeos'],
  [/^(minha )?pasta( do usu[áa]rio| pessoal)?$|^in[íi]cio$/, '.', 'pasta do usuário'],
];

const MODULES = [
  [/^(vis[ãa]o|tela|captura)$/, 'visao'],
  [/^(controle|teclado|mouse)$/, 'controle'],
  [/^arquivos$/, 'arquivos'],
  [/^programas$/, 'programas'],
  [/^(web|navegador|internet)$/, 'web'],
  [/^sess[ãa]o$/, 'sessao'],
  [/^(casa|luzes|automa[çc][ãa]o|minha casa)$/, 'casa'],
  [/^(celular|telefone|conectar (o )?celular|qr ?code)$/, 'celular'],
  [/^(ajustes|configura[çc][õo]es|apar[êe]ncia|tema)$/, 'ajustes'],
];

const KEY_NAMES = {
  control: 'ctrl', controle: 'ctrl', ctrl: 'ctrl', alt: 'alt', shift: 'shift',
  windows: 'win', win: 'win', enter: 'enter', entrar: 'enter', tab: 'tab',
  esc: 'esc', escape: 'esc', 'espaço': 'space', espaco: 'space', space: 'space',
  apagar: 'backspace', backspace: 'backspace', deletar: 'delete', delete: 'delete', del: 'delete',
  cima: 'up', baixo: 'down', esquerda: 'left', direita: 'right',
  up: 'up', down: 'down', left: 'left', right: 'right',
  home: 'home', end: 'end', pageup: 'pageup', pagedown: 'pagedown',
};

const SHORTCUTS = [
  [/^copiar$/, ['ctrl', 'c'], 'Copiar'],
  [/^colar$/, ['ctrl', 'v'], 'Colar'],
  [/^recortar$/, ['ctrl', 'x'], 'Recortar'],
  [/^desfazer$/, ['ctrl', 'z'], 'Desfazer'],
  [/^refazer$/, ['ctrl', 'y'], 'Refazer'],
  [/^salvar$/, ['ctrl', 's'], 'Salvar'],
  [/^selecionar tudo$/, ['ctrl', 'a'], 'Selecionar tudo'],
  [/^(localizar|procurar na p[áa]gina)$/, ['ctrl', 'f'], 'Localizar'],
  [/^imprimir$/, ['ctrl', 'p'], 'Imprimir'],
  [/^nova aba$/, ['ctrl', 't'], 'Nova aba'],
  [/^(mostrar )?([áa]rea de trabalho)$/, ['win', 'd'], 'Mostrar a área de trabalho'],
  [/^(alternar|trocar de) janela$/, ['alt', 'tab'], 'Alternar janela'],
  [/^atualizar$/, ['f5'], 'Atualizar'],
  [/^renomear$/, ['f2'], 'Renomear'],
];

export const HELP_LINES = [
  'capturar tela · abrir visão',
  'abrir calculadora | bloco de notas | paint | word | excel | powerpoint | explorador',
  'abrir youtube.com · pesquisar previsão do tempo',
  'digitar Bom dia a todos',
  'pressionar enter · atalho ctrl+c · copiar · colar · salvar · desfazer',
  'rolar para baixo 5 · rolar para cima',
  'abrir documentos | downloads | área de trabalho | imagens',
  'tela cheia · encerrar sessão · desligar jarvis',
];

function clean(text) {
  return String(text || '')
    .trim()
    .replace(/\s+/g, ' ')
    .replace(/[.!?]+$/, '');
}

function looksLikeUrl(word) {
  return /^(https?:\/\/)?([\w-]+\.)+[a-z]{2,}(:\d+)?(\/\S*)?$/i.test(word);
}

export function normalizeUrl(raw) {
  const value = String(raw || '').trim();
  if (!value) return null;
  // Qualquer esquema que não seja http/https é recusado (javascript:, file:, ftp:...).
  if (/^[a-z][a-z0-9+.-]*:(?!\d)/i.test(value) && !/^https?:\/\//i.test(value)) return null;
  const withScheme = /^https?:\/\//i.test(value) ? value : 'https://' + value;
  try {
    const url = new URL(withScheme);
    if (url.protocol !== 'https:' && url.protocol !== 'http:') return null;
    if (!url.hostname || url.username || url.password) return null;
    return url.href;
  } catch (_) {
    return null;
  }
}

export function parseKeys(spec) {
  const parts = String(spec || '').toLowerCase().split(/\s*\+\s*|\s+/).filter(Boolean);
  if (!parts.length || parts.length > 4) return null;
  const keys = [];
  for (const part of parts) {
    let key = KEY_NAMES[part] || part;
    if (/^f\d{1,2}$/.test(key) || /^[a-z]$/.test(key) || Object.values(KEY_NAMES).includes(key)) keys.push(key);
    else return null;
  }
  return keys;
}

// Frases faladas chegam com "Jarvis," no começo e ponto no final: limpa antes de interpretar.
export function cleanSpoken(input) {
  return String(input || '')
    .replace(/^\s*(ok|ei|hey|e a[íi]|oi|ol[áa])?[\s,]*(jarvis|j[áa]rvis|jarves|jarbas|javas)[\s,.!?:]*/i, '')
    .replace(/[.!?…]+\s*$/, '')
    .trim();
}

const CHAT = [
  [/^(oi|ol[áa]|e a[íi]|bom dia|boa tarde|boa noite|jarvis|tudo bem|como (voc[êe] )?est[áa]|como vai)( jarvis)?$/, 'greet'],
  [/^(que horas s[ãa]o|me diga as horas|horas)$/, 'time'],
  [/^(que dia [ée] hoje|qual (a|[ée] a) data( de hoje)?|data de hoje|hoje [ée] que dia)$/, 'date'],
  [/^(quem [ée] voc[êe]|o que voc[êe] [ée]|se apresente|apresente-se|qual (o|[ée] o) seu nome)$/, 'who'],
  [/^(obrigad[oa]|valeu|muito obrigad[oa])$/, 'thanks'],
  [/^(voc[êe] est[áa] (a[íi]|me ouvindo|ouvindo)|est[áa] me ouvindo|teste|testando)$/, 'ping'],
];

export function chatReply(kind, now = new Date(), name = 'senhor') {
  const h = now.getHours();
  const saud = h < 12 ? 'Bom dia' : h < 18 ? 'Boa tarde' : 'Boa noite';
  switch (kind) {
    case 'greet': return `${saud}, ${name}. Todos os sistemas operacionais. Em que posso ajudar?`;
    case 'time': return `São ${String(h).padStart(2, '0')} horas e ${String(now.getMinutes()).padStart(2, '0')} minutos, ${name}.`;
    case 'date': return 'Hoje é ' + now.toLocaleDateString('pt-BR', { weekday: 'long', day: 'numeric', month: 'long', year: 'numeric' }) + '.';
    case 'who': return `Eu sou o JARVIS, seu assistente pessoal da RMD. Posso abrir programas, pesquisar na internet, digitar, capturar a tela e controlar o computador quando o senhor pedir.`;
    case 'thanks': return `Às suas ordens, ${name}.`;
    case 'ping': return `Estou ouvindo, ${name}. Pode falar.`;
    default: return '';
  }
}

export function parseCommand(input) {
  const raw = clean(input);
  const original = cleanSpoken(raw);
  const text = original.toLowerCase();
  if (!text) return raw ? { type: 'chat', kind: 'ping' } : { type: 'empty' };

  if (/^(ajuda|comandos|o que voc[êe] (faz|sabe fazer)|help)$/.test(text)) return { type: 'help' };
  for (const [pattern, kind] of CHAT) if (pattern.test(text)) return { type: 'chat', kind };
  if (/^(capturar|mostrar|ver|atualizar) (a )?tela$|^(print|captura de tela)$/.test(text)) return { type: 'capture' };
  if (/^(tela cheia|modo tela cheia|sair da tela cheia)$/.test(text)) return { type: 'fullscreen' };
  if (/^(encerrar|sair da|fechar a) sess[ãa]o$|^bloquear$/.test(text)) return { type: 'logout' };
  if (/^(desligar|encerrar|fechar) (o )?jarvis$/.test(text)) return { type: 'shutdown' };
  if (/^(ligar|ativar|abrir) (o )?microfone$|^(desligar|desativar|fechar) (o )?microfone$/.test(text)) {
    return { type: 'mic', on: /^(ligar|ativar|abrir)/.test(text) };
  }

  // Digitação: mantém o texto como o usuário escreveu.
  let match = original.match(/^(digitar|digite|escrever|escreva)\s*[:\-]?\s+(.+)$/i);
  if (match) return { type: 'type', text: match[2] };

  match = text.match(/^(pesquisar|pesquise|buscar|busque|procurar|procure)( por| sobre)?\s+(.+)$/);
  if (match) {
    const query = original.slice(original.length - match[3].length);
    return { type: 'url', url: 'https://www.google.com/search?q=' + encodeURIComponent(query), label: 'Pesquisa: ' + query };
  }

  match = text.match(/^rolar( a p[áa]gina)?( para| pra)? (baixo|cima)(\s+(\d{1,2}))?$/);
  if (match) {
    const amount = Math.min(20, Math.max(1, parseInt(match[5] || '5', 10)));
    return { type: 'scroll', clicks: match[3] === 'cima' ? amount : -amount };
  }

  match = text.match(/^(pressionar|pressione|apertar|aperte|tecla|atalho)\s+(.+)$/);
  if (match) {
    const keys = parseKeys(match[2]);
    return keys ? { type: 'hotkey', keys, label: keys.join(' + ').toUpperCase() } : { type: 'unknown', reason: 'keys' };
  }

  for (const [pattern, keys, label] of SHORTCUTS) {
    if (pattern.test(text)) return { type: 'hotkey', keys, label };
  }

  match = text.match(/^(abrir|abra|abre|iniciar|inicie|executar|execute|ir para|ir pra|acessar|acesse|navegar para|mostrar|listar)\s+(.+)$/);
  if (match) {
    const target = match[2].replace(/^(o |a |os |as )?(m[óo]dulo |pasta |programa |site )/, '$1').trim();
    for (const [pattern, app, label] of APPS) {
      if (pattern.test(target)) return { type: 'app', app, label };
    }
    for (const [pattern, path, label] of FOLDERS) {
      if (pattern.test(target)) return { type: 'folder', path, label };
    }
    for (const [pattern, id] of MODULES) {
      if (pattern.test(target)) return { type: 'module', id };
    }
    const rawTarget = original.slice(original.length - match[2].length).replace(/^(o |a )?site\s+/i, '');
    if (looksLikeUrl(rawTarget)) {
      const url = normalizeUrl(rawTarget);
      if (url) return { type: 'url', url, label: url };
    }
  }

  if (looksLikeUrl(original)) {
    const url = normalizeUrl(original);
    if (url) return { type: 'url', url, label: url };
  }

  for (const [pattern, id] of MODULES) {
    if (pattern.test(text)) return { type: 'module', id };
  }
  return { type: 'unknown' };
}
