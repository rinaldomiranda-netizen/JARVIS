// Módulos holográficos do JARVIS: aparecem ao redor do núcleo e abrem
// janelas translúcidas só quando o usuário pede. Cada botão chama uma rota real do agente.

export const ICONS = {
  visao: 'M2 12s4-7 10-7 10 7 10 7-4 7-10 7S2 12 2 12zM12 9a3 3 0 1 0 0 6a3 3 0 0 0 0-6z',
  controle: 'M3 7h18v10H3zM6.5 10.5h1M10 10.5h1M13.5 10.5h1M17 10.5h.5M7 14h10',
  arquivos: 'M3 6h6l2 2h10v11H3zM3 10h18',
  programas: 'M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h6v6h-6z',
  web: 'M12 3a9 9 0 1 0 0 18a9 9 0 0 0 0-18zM3 12h18M12 3c3.2 3 3.2 15 0 18M12 3c-3.2 3-3.2 15 0 18',
  sessao: 'M12 3v8M6.3 6.3a8 8 0 1 0 11.4 0',
  ajustes: 'M4 6h10M18 6h2M4 12h4M12 12h8M4 18h12M20 18h0M16 4v4M10 10v4M18 16v4',
  folder: 'M3 6h6l2 2h10v11H3z',
  file: 'M6 3h9l4 4v14H6zM15 3v4h4',
  blocked: 'M6 3h9l4 4v14H6zM9 11l6 6M15 11l-6 6',
  close: 'M5 5l14 14M19 5L5 19',
};

const APP_INFO = {
  notepad: ['BLOCO DE NOTAS', 'M6 3h9l4 4v14H6zM9 10h7M9 14h7M9 18h4'],
  calculator: ['CALCULADORA', 'M6 3h12v18H6zM9 6h6v3H9zM9 13h1M12 13h1M15 13h1M9 17h1M12 17h1M15 17h1'],
  explorer: ['EXPLORADOR', 'M3 6h6l2 2h10v11H3zM3 10h18'],
  paint: ['PAINT', 'M4 20c3 0 4-2 4-4l9-9 3 3-9 9c-2 0-4 1-4 4zM14 6l4 4'],
  word: ['WORD', 'M4 5h16v14H4zM7 9l2 6 3-5 3 5 2-6'],
  excel: ['EXCEL', 'M4 5h16v14H4zM8 9l8 6M16 9l-8 6'],
  powerpoint: ['POWERPOINT', 'M4 5h16v14H4zM9 9h4a2 2 0 0 1 0 4H9zM9 9v7'],
};

const KEY_LABELS = {
  enter: 'Enter', tab: 'Tab', esc: 'Esc', space: 'Espaço', backspace: 'Apagar', delete: 'Delete',
  up: '↑', down: '↓', left: '←', right: '→', home: 'Home', end: 'End', pageup: 'PgUp', pagedown: 'PgDn',
  f2: 'F2', f5: 'F5', f11: 'F11',
};
const SHORTCUTS = [
  ['Copiar', ['ctrl', 'c']], ['Colar', ['ctrl', 'v']], ['Recortar', ['ctrl', 'x']],
  ['Desfazer', ['ctrl', 'z']], ['Refazer', ['ctrl', 'y']], ['Salvar', ['ctrl', 's']],
  ['Selecionar tudo', ['ctrl', 'a']], ['Localizar', ['ctrl', 'f']], ['Imprimir', ['ctrl', 'p']],
  ['Nova aba', ['ctrl', 't']], ['Nova janela', ['ctrl', 'n']], ['Alternar janela', ['alt', 'tab']],
  ['Área de trabalho', ['win', 'd']], ['Explorador', ['win', 'e']], ['Atualizar', ['f5']], ['Renomear', ['f2']],
];
const QUICK_FOLDERS = [['.', 'PASTA DO USUÁRIO'], ['Documents', 'DOCUMENTOS'], ['Downloads', 'DOWNLOADS'], ['Desktop', 'ÁREA DE TRABALHO'], ['Pictures', 'IMAGENS']];

export const MODULE_LIST = [
  { id: 'visao', label: 'VISÃO', angle: 215, title: 'VISÃO · TELA DO COMPUTADOR', wide: true },
  { id: 'controle', label: 'CONTROLE', angle: 180, title: 'CONTROLE · TECLADO E ROLAGEM' },
  { id: 'arquivos', label: 'ARQUIVOS', angle: 145, title: 'ARQUIVOS · PASTA DO USUÁRIO', wide: true },
  { id: 'ajustes', label: 'AJUSTES', angle: 270, title: 'AJUSTES · APARÊNCIA' },
  { id: 'programas', label: 'PROGRAMAS', angle: 325, title: 'PROGRAMAS PERMITIDOS' },
  { id: 'web', label: 'WEB', angle: 0, title: 'WEB · ENDEREÇOS E PESQUISA' },
  { id: 'sessao', label: 'SESSÃO', angle: 35, title: 'SESSÃO · SEGURANÇA' },
];

function h(tag, props = {}, ...children) {
  const node = document.createElement(tag);
  for (const [key, value] of Object.entries(props)) {
    if (value === undefined || value === null || value === false) continue;
    if (key === 'class') node.className = value;
    else if (key === 'text') node.textContent = value;
    else if (key.startsWith('on')) node.addEventListener(key.slice(2), value);
    else node.setAttribute(key, value === true ? '' : value);
  }
  for (const child of children.flat()) if (child) node.append(child);
  return node;
}
function icon(path, cls = 'ico') {
  const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
  svg.setAttribute('viewBox', '0 0 24 24');
  svg.setAttribute('class', cls);
  const p = document.createElementNS('http://www.w3.org/2000/svg', 'path');
  p.setAttribute('d', path);
  svg.append(p);
  return svg;
}
function hexOutline() {
  const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
  svg.setAttribute('viewBox', '0 0 100 100');
  svg.setAttribute('class', 'hex-line');
  svg.setAttribute('preserveAspectRatio', 'none');
  const poly = document.createElementNS('http://www.w3.org/2000/svg', 'polygon');
  poly.setAttribute('points', '25,3 75,3 100,50 75,97 25,97 0,50');
  svg.append(poly);
  return svg;
}

export function createModules(ctx) {
  const orbit = document.getElementById('orbit');
  const layer = document.getElementById('windows');
  const hud = document.getElementById('hud');
  let open = null;   // { id, node, cleanup }
  const state = { dir: '.', parent: null, screenUrl: null, mode: 'click', autoRecapture: true };

  // nós em órbita
  for (const mod of MODULE_LIST) {
    const node = h('button', { class: 'node', type: 'button', 'data-module': mod.id, 'aria-label': 'Abrir módulo ' + mod.label, style: `--a:${mod.angle}deg` },
      h('span', { class: 'hex' }), hexOutline(), icon(ICONS[mod.id]), h('span', { class: 'lbl', text: mod.label }));
    node.addEventListener('click', () => (open && open.id === mod.id ? close() : show(mod.id)));
    orbit.append(node);
  }

  function close() {
    if (!open) return;
    const current = open;
    open = null;
    if (current.cleanup) current.cleanup();
    current.node.classList.add('closing');
    setTimeout(() => current.node.remove(), 300);
    hud.classList.remove('window-open');
    orbit.querySelectorAll('.node').forEach(n => n.classList.remove('active'));
  }

  function show(id, options = {}) {
    const mod = MODULE_LIST.find(m => m.id === id);
    if (!mod) return;
    if (open && open.id === id) { if (options.after) options.after(); return; }
    if (open) close();
    const body = h('div', { class: 'win-body' });
    const panel = h('section', { class: 'holo', 'data-code': 'MOD-' + String(MODULE_LIST.indexOf(mod) + 1).padStart(2, '0') },
      h('div', { class: 'win-head' },
        h('h2', { class: 'holo-title', text: mod.title }),
        h('button', { class: 'win-close', type: 'button', 'aria-label': 'Fechar módulo', onclick: close }, icon(ICONS.close))),
      body);
    const node = h('div', { class: 'win' + (mod.wide ? ' wide' : ''), role: 'dialog', 'aria-label': mod.title }, panel);
    layer.append(node);
    hud.classList.add('window-open');
    orbit.querySelectorAll('.node').forEach(n => n.classList.toggle('active', n.dataset.module === id));
    const cleanup = RENDER[id](body, options);
    open = { id, node, cleanup };
    ctx.log('Módulo ' + mod.label + ' aberto.', 'info');
    if (options.after) options.after();
  }

  // ---------------- VISÃO ----------------
  async function capture() {
    const response = await ctx.call('/screen', { label: 'Capturar a tela', kind: 'read' });
    if (!response) return false;
    const blob = await response.blob();
    if (state.screenUrl) URL.revokeObjectURL(state.screenUrl);
    state.screenUrl = URL.createObjectURL(blob);
    const img = layer.querySelector('#screen-img');
    if (img) { img.src = state.screenUrl; img.hidden = false; layer.querySelector('#screen-empty').hidden = true; }
    ctx.log('Tela capturada.', 'ok');
    return true;
  }
  function pointFrom(event, img) {
    const rect = img.getBoundingClientRect();
    const screen = ctx.session().screen;
    const x = Math.min(screen.width - 1, Math.max(0, Math.round((event.clientX - rect.left) * screen.width / rect.width)));
    const y = Math.min(screen.height - 1, Math.max(0, Math.round((event.clientY - rect.top) * screen.height / rect.height)));
    return { x, y };
  }
  async function pointer(mode, x, y) {
    let ok;
    if (mode === 'move') ok = await ctx.act('/move', { x, y }, `Mover o ponteiro para ${x}, ${y}`);
    else if (mode === 'double') ok = await ctx.act('/click', { x, y, button: 'left', clicks: 2 }, `Duplo clique em ${x}, ${y}`);
    else if (mode === 'right') ok = await ctx.act('/click', { x, y, button: 'right' }, `Clique direito em ${x}, ${y}`);
    else ok = await ctx.act('/click', { x, y, button: 'left' }, `Clique em ${x}, ${y}`);
    if (ok && state.autoRecapture) setTimeout(capture, 450);
  }

  const RENDER = {
    visao(body) {
      const coords = h('span', { class: 'readout', text: 'x: --  y: --' });
      const modes = [['click', 'CLIQUE'], ['double', 'DUPLO'], ['right', 'DIREITO'], ['move', 'MOVER']];
      const seg = h('div', { class: 'seg', role: 'group', 'aria-label': 'Modo do clique na imagem' },
        modes.map(([value, label]) => h('button', { type: 'button', 'aria-pressed': String(state.mode === value), text: label,
          onclick: e => { state.mode = value; seg.querySelectorAll('button').forEach(b => b.setAttribute('aria-pressed', String(b === e.currentTarget))); } })));
      const auto = h('input', { type: 'checkbox' });
      auto.checked = state.autoRecapture;
      auto.addEventListener('change', () => { state.autoRecapture = auto.checked; });
      const img = h('img', { id: 'screen-img', alt: 'Captura da tela do computador', hidden: !state.screenUrl, src: state.screenUrl || undefined, draggable: 'false' });
      img.addEventListener('mousemove', e => { const p = pointFrom(e, img); coords.textContent = `x: ${p.x}  y: ${p.y}`; });
      img.addEventListener('click', e => { const p = pointFrom(e, img); xField.value = p.x; yField.value = p.y; pointer(state.mode, p.x, p.y); });
      img.addEventListener('contextmenu', e => e.preventDefault());
      const xField = h('input', { class: 'field sm', type: 'number', min: '0', placeholder: 'X', 'aria-label': 'Posição X' });
      const yField = h('input', { class: 'field sm', type: 'number', min: '0', placeholder: 'Y', 'aria-label': 'Posição Y' });
      const typed = () => {
        const x = parseInt(xField.value, 10), y = parseInt(yField.value, 10);
        if (Number.isNaN(x) || Number.isNaN(y) || x < 0 || y < 0) { ctx.respond('Informe valores válidos para X e Y.', 'bad'); return null; }
        return { x, y };
      };
      body.append(
        h('div', { class: 'row' },
          h('button', { class: 'hbtn hbtn-prime', type: 'button', text: 'CAPTURAR TELA', onclick: capture }),
          seg,
          h('label', { class: 'toggle' }, auto, 'Recapturar após cada ação'),
          coords),
        h('div', { class: 'screen-box' },
          img,
          h('div', { id: 'screen-empty', class: 'empty', hidden: !!state.screenUrl, text: 'Nenhuma captura ainda. A tela só é capturada quando você pede.' })),
        h('div', { class: 'row' },
          xField, yField,
          h('button', { class: 'hbtn hbtn-sm', type: 'button', text: 'MOVER PONTEIRO', onclick: () => { const p = typed(); if (p) pointer('move', p.x, p.y); } }),
          h('button', { class: 'hbtn hbtn-sm', type: 'button', text: 'CLICAR EM X, Y', onclick: () => { const p = typed(); if (p) pointer(state.mode === 'move' ? 'click' : state.mode, p.x, p.y); } })),
        h('p', { class: 'hint', text: 'Clique na imagem para agir no ponto correspondente da tela. Trava de segurança: levar o mouse ao canto superior esquerdo interrompe qualquer ação.' }));
    },

    // ---------------- CONTROLE ----------------
    controle(body) {
      const allowed = new Set(ctx.session().keys || []);
      const text = h('textarea', { class: 'field', maxlength: '2000', placeholder: 'Texto que o JARVIS vai digitar no programa em foco', 'aria-label': 'Texto para digitar' });
      const amount = h('input', { type: 'range', min: '1', max: '20', value: '5', 'aria-label': 'Intensidade da rolagem' });
      const amountLabel = h('span', { class: 'readout', text: '5' });
      amount.addEventListener('input', () => { amountLabel.textContent = amount.value; });
      const keys = Object.keys(KEY_LABELS).filter(k => allowed.has(k));
      body.append(
        h('div', { class: 'group' },
          h('div', { class: 'group-title', text: 'DIGITAR TEXTO' }),
          text,
          h('div', { class: 'row' },
            h('button', { class: 'hbtn hbtn-prime', type: 'button', text: 'DIGITAR', onclick: () => {
              if (!text.value) { ctx.respond('Escreva o texto que deseja digitar.', 'bad'); return; }
              ctx.act('/type', { text: text.value }, `Digitar ${text.value.length} caracteres`);
            } }),
            h('span', { class: 'hint', text: 'Antes, deixe em foco o campo onde o texto deve entrar (use o módulo Visão).' }))),
        h('div', { class: 'group' },
          h('div', { class: 'group-title', text: 'TECLAS' }),
          h('div', { class: 'keys' }, keys.map(k => h('button', { class: 'key', type: 'button', text: KEY_LABELS[k],
            onclick: () => ctx.act('/hotkey', { keys: [k] }, 'Tecla ' + KEY_LABELS[k]) })))),
        h('div', { class: 'group' },
          h('div', { class: 'group-title', text: 'ATALHOS' }),
          h('div', { class: 'chips' }, SHORTCUTS.filter(([, combo]) => combo.every(k => allowed.has(k))).map(([label, combo]) =>
            h('button', { class: 'chip-btn', type: 'button', onclick: () => ctx.act('/hotkey', { keys: combo }, 'Atalho ' + label) },
              label, h('kbd', { text: combo.join('+').toUpperCase() }))))),
        h('div', { class: 'group' },
          h('div', { class: 'group-title', text: 'ROLAGEM' }),
          h('div', { class: 'row' },
            h('button', { class: 'hbtn hbtn-sm', type: 'button', text: '▲ PARA CIMA', onclick: () => ctx.act('/scroll', { clicks: +amount.value }, `Rolar para cima (${amount.value})`) }),
            h('button', { class: 'hbtn hbtn-sm', type: 'button', text: '▼ PARA BAIXO', onclick: () => ctx.act('/scroll', { clicks: -amount.value }, `Rolar para baixo (${amount.value})`) }),
            amount, amountLabel)));
    },

    // ---------------- ARQUIVOS ----------------
    arquivos(body, options = {}) {
      const crumb = h('span', { class: 'crumb' });
      const up = h('button', { class: 'hbtn hbtn-sm', type: 'button', text: '▲ SUBIR', onclick: () => state.parent !== null && list(state.parent) });
      const grid = h('div', { class: 'files' });
      body.append(
        h('div', { class: 'quick' }, QUICK_FOLDERS.map(([path, label]) => h('button', { class: 'hbtn hbtn-sm', type: 'button', text: label, onclick: () => list(path) }))),
        h('div', { class: 'row' }, up, crumb,
          h('button', { class: 'hbtn hbtn-sm', type: 'button', text: 'ABRIR NO EXPLORADOR', style: 'margin-left:auto',
            onclick: () => ctx.act('/open-item', { path: state.dir }, 'Abrir a pasta no Explorador') })),
        grid,
        h('p', { class: 'hint', text: 'Somente a pasta do usuário. Abre documentos, planilhas, apresentações, PDF, textos, imagens, áudio e vídeo; programas e scripts ficam bloqueados.' }));
      async function list(path) {
        const data = await ctx.read('/list-dir', { path }, 'Listar ' + (path === '.' ? 'a pasta do usuário' : path));
        if (!data) return;
        state.dir = data.path;
        state.parent = data.parent;
        crumb.textContent = 'PASTA DO USUÁRIO' + (data.path === '.' ? '' : ' › ' + data.path.split('/').join(' › '));
        up.disabled = data.parent === null;
        grid.replaceChildren();
        if (!data.entries.length) grid.append(h('div', { class: 'hint', text: 'Pasta vazia.' }));
        for (const entry of data.entries) {
          const target = data.path === '.' ? entry.name : data.path + '/' + entry.name;
          const isFolder = entry.kind === 'folder';
          grid.append(h('button', {
            class: 'file', type: 'button', disabled: !entry.openable,
            title: isFolder ? 'Entrar na pasta' : entry.openable ? 'Abrir documento' : 'Tipo de arquivo bloqueado por segurança',
            onclick: () => (isFolder ? list(target) : ctx.act('/open-item', { path: target }, 'Abrir ' + entry.name)),
          }, icon(isFolder ? ICONS.folder : entry.openable ? ICONS.file : ICONS.blocked), h('span', { text: entry.name })));
        }
        ctx.log(`Pasta listada: ${data.path === '.' ? 'pasta do usuário' : data.path} (${data.entries.length} itens).`, 'info');
      }
      list(options.path || state.dir || '.');
    },

    // ---------------- PROGRAMAS ----------------
    programas(body) {
      const apps = (ctx.session().apps || []).filter(a => APP_INFO[a]);
      body.append(
        h('div', { class: 'apps' }, apps.map(app => h('button', { class: 'app', type: 'button',
          onclick: () => ctx.act('/open-app', { app }, 'Abrir ' + APP_INFO[app][0].toLowerCase()) },
          icon(APP_INFO[app][1]), h('span', { text: APP_INFO[app][0] })))),
        h('p', { class: 'hint', text: 'Só estes programas podem ser abertos pelo JARVIS. Word, Excel e PowerPoint precisam estar instalados no computador.' }));
    },

    // ---------------- WEB ----------------
    web(body) {
      const address = h('input', { class: 'field', type: 'text', placeholder: 'endereço, por exemplo gov.br', 'aria-label': 'Endereço web', style: 'flex:1;min-width:220px' });
      const search = h('input', { class: 'field', type: 'text', placeholder: 'o que você quer pesquisar', 'aria-label': 'Pesquisa', style: 'flex:1;min-width:220px' });
      const go = () => ctx.openAddress(address.value);
      const find = () => { if (search.value.trim()) ctx.openUrl('https://www.google.com/search?q=' + encodeURIComponent(search.value.trim()), 'Pesquisa: ' + search.value.trim()); };
      address.addEventListener('keydown', e => { if (e.key === 'Enter') go(); });
      search.addEventListener('keydown', e => { if (e.key === 'Enter') find(); });
      body.append(
        h('div', { class: 'group' }, h('div', { class: 'group-title', text: 'ABRIR ENDEREÇO' }),
          h('div', { class: 'row' }, address, h('button', { class: 'hbtn hbtn-prime', type: 'button', text: 'ABRIR', onclick: go }))),
        h('div', { class: 'group' }, h('div', { class: 'group-title', text: 'PESQUISAR NA WEB' }),
          h('div', { class: 'row' }, search, h('button', { class: 'hbtn', type: 'button', text: 'PESQUISAR', onclick: find }))),
        h('p', { class: 'hint', text: 'Abre no navegador padrão do computador. Só endereços http e https são aceitos.' }));
      setTimeout(() => address.focus(), 80);
    },

    // ---------------- SESSÃO ----------------
    sessao(body) {
      const info = ctx.session();
      const line = (label, value) => h('div', { class: 'row' }, h('span', { class: 'group-title', style: 'margin:0;min-width:180px', text: label }), h('span', { class: 'readout', text: value }));
      body.append(
        line('SESSÃO', 'AUTORIZADA · CHAVE SÓ NA MEMÓRIA'),
        line('CANAL', location.host + ' · somente este computador'),
        line('VERSÃO DO AGENTE', info.version || '--'),
        line('TELA', info.screen ? `${info.screen.width} × ${info.screen.height}` : '--'),
        line('TRAVA DO MOUSE', 'ATIVA · canto superior esquerdo interrompe'),
        h('div', { class: 'row', style: 'margin-top:18px' },
          h('button', { class: 'hbtn', type: 'button', text: 'TELA CHEIA', onclick: ctx.toggleFullscreen }),
          h('button', { class: 'hbtn', type: 'button', text: 'ENCERRAR SESSÃO', onclick: () => ctx.logout('Sessão encerrada. A chave foi apagada desta página.') }),
          h('button', { class: 'hbtn hbtn-danger', type: 'button', text: 'DESLIGAR JARVIS', onclick: ctx.shutdown })),
        h('p', { class: 'hint', text: 'Encerrar sessão apaga a chave desta tela. Desligar JARVIS fecha o agente neste computador; para voltar, abra o Iniciar-JARVIS.' }));
    },

    // ---------------- AJUSTES ----------------
    ajustes(body) {
      const prefs = ctx.prefs();
      const themes = [['escuro', 'ESCURO'], ['medio', 'MÉDIO'], ['claro', 'CLARO']];
      const seg = h('div', { class: 'seg', role: 'group', 'aria-label': 'Tema' }, themes.map(([value, label]) =>
        h('button', { type: 'button', 'aria-pressed': String(prefs.theme === value), text: label, onclick: e => {
          seg.querySelectorAll('button').forEach(b => b.setAttribute('aria-pressed', String(b === e.currentTarget)));
          ctx.savePrefs({ theme: value });
        } })));
      const company = h('input', { class: 'field', type: 'text', maxlength: '60', value: prefs.company, 'aria-label': 'Nome da empresa', style: 'max-width:360px' });
      company.addEventListener('input', () => ctx.savePrefs({ company: company.value }));
      const toggle = (key, label, extra) => {
        const box = h('input', { type: 'checkbox' });
        box.checked = !!prefs[key];
        box.addEventListener('change', () => ctx.savePrefs({ [key]: box.checked }));
        return h('label', { class: 'toggle' }, box, label, extra ? h('span', { class: 'muted', text: ' ' + extra }) : null);
      };
      body.append(
        h('div', { class: 'group' }, h('div', { class: 'group-title', text: 'TEMA' }), seg),
        h('div', { class: 'group' }, h('div', { class: 'group-title', text: 'NOME DA EMPRESA' }), company),
        h('div', { class: 'group' }, h('div', { class: 'group-title', text: 'COMPORTAMENTO' }),
          h('div', { style: 'display:grid;gap:10px' },
            toggle('fullscreen', 'Entrar em tela cheia ao autorizar'),
            toggle('speak', 'Responder em voz alta', ctx.canSpeak() ? '(voz masculina em português do Windows/Edge)' : '(não disponível neste navegador)'),
            toggle('calm', 'Animações reduzidas'))),
        h('p', { class: 'hint', text: 'Estas preferências ficam salvas neste computador. A chave de acesso nunca é salva.' }));
    },
  };

  return {
    show, close,
    isOpen: id => !!open && (!id || open.id === id),
    capture: async () => { show('visao'); return capture(); },
    openFolder: path => { if (open && open.id === 'arquivos') close(); show('arquivos', { path }); },
    reset() { close(); if (state.screenUrl) URL.revokeObjectURL(state.screenUrl); state.screenUrl = null; state.dir = '.'; state.parent = null; },
  };
}
