// Módulos holográficos do JARVIS: aparecem ao redor do núcleo e abrem
// janelas translúcidas só quando o usuário pede. Cada botão chama uma rota real do agente.

import { GEMINI_VOICES, GEMINI_VOICE_NOTES } from './brain.js';
export const ICONS = {
  visao: 'M2 12s4-7 10-7 10 7 10 7-4 7-10 7S2 12 2 12zM12 9a3 3 0 1 0 0 6a3 3 0 0 0 0-6z',
  controle: 'M3 7h18v10H3zM6.5 10.5h1M10 10.5h1M13.5 10.5h1M17 10.5h.5M7 14h10',
  arquivos: 'M3 6h6l2 2h10v11H3zM3 10h18',
  programas: 'M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h6v6h-6z',
  web: 'M12 3a9 9 0 1 0 0 18a9 9 0 0 0 0-18zM3 12h18M12 3c3.2 3 3.2 15 0 18M12 3c-3.2 3-3.2 15 0 18',
  sessao: 'M12 3v8M6.3 6.3a8 8 0 1 0 11.4 0',
  celular: 'M8 2h8a2 2 0 0 1 2 2v16a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2zM11 18h2',
  casa: 'M3 11l9-7 9 7M5 9.5V20h14V9.5M10 20v-5h4v5',
  luz: 'M9 18h6M10 21h4M12 3a6 6 0 0 0-3.5 10.9c.6.5 1 1.2 1 2.1h5c0-.9.4-1.6 1-2.1A6 6 0 0 0 12 3z',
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
  { id: 'ajustes', label: 'AJUSTES', angle: 270, title: 'AJUSTES · APARÊNCIA, VOZ E DESENVOLVEDOR RMD', wide: true },
  { id: 'programas', label: 'PROGRAMAS', angle: 325, title: 'PROGRAMAS PERMITIDOS' },
  { id: 'web', label: 'WEB', angle: 0, title: 'WEB · ENDEREÇOS E PESQUISA' },
  { id: 'sessao', label: 'SESSÃO', angle: 35, title: 'SESSÃO · SEGURANÇA' },
  { id: 'casa', label: 'CASA', angle: 110, title: 'CASA · LUZES DA AUTOMAÇÃO RESIDENCIAL', wide: true },
  { id: 'celular', label: 'CELULAR', angle: 70, title: 'CELULAR · CONECTAR O JARVIS DO CELULAR', wide: true },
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

const ACTION_LABELS = {
  abrir_programa: 'Abrir programas', abrir_site: 'Abrir sites', pesquisar: 'Pesquisar na internet',
  digitar: 'Digitar textos', atalho: 'Apertar atalhos de teclado', rolar: 'Rolar a página',
  pastas: 'Abrir pastas', capturar_tela: 'Capturar a tela',
};
const MODULE_LABELS = { visao: 'Visão', controle: 'Controle', arquivos: 'Arquivos', programas: 'Programas', web: 'Web', sessao: 'Sessão', ajustes: 'Ajustes', celular: 'Celular', casa: 'Casa' };

export function createModules(ctx) {
  const orbit = document.getElementById('orbit');
  const layer = document.getElementById('windows');
  const hud = document.getElementById('hud');
  let open = null;   // { id, node, cleanup }
  const state = { dir: '.', parent: null, screenUrl: null, mode: 'click', autoRecapture: true };
  let dev = '';   // sessão da área Desenvolvedor RMD: só na memória desta tela, vence em 30 minutos sem uso
  let devBoxRef = null;   // a área aberta agora, para voltar à senha quando a sessão acabar
  let devNotice = '';     // aviso mostrado dentro da própria área (senha errada, sessão vencida...)
  const devHeaders = () => ({ 'X-Jarvis-Dev': dev });
  // Campo secreto sem "type=password": o Edge/Chrome não oferece salvar nem preenche sozinho.
  // (Antes, o navegador guardava a chave de acesso ou a chave do Gemini como "senha" e depois
  // enchia o campo da senha do Desenvolvedor com ela: a senha digitada ia junto e dava "Senha incorreta".)
  function secretInput(attrs) {
    const input = h('input', { class: 'field secret', type: 'text', autocomplete: 'off', autocapitalize: 'off', spellcheck: 'false',
      'data-lpignore': 'true', 'data-1p-ignore': 'true', 'data-form-type': 'other', name: 'j' + Math.random().toString(36).slice(2), ...attrs });
    input.value = '';
    return input;
  }
  function forgetDeveloper(notice = '') {
    dev = '';
    devNotice = notice;
    if (devBoxRef && devBoxRef.isConnected) renderDeveloper(devBoxRef);
  }
  async function devCall(path, method = 'GET', body, label = 'Desenvolvedor RMD') {
    try {
      const response = await ctx.api(path, { method, body, label, kind: 'read', headers: devHeaders() });
      return await response.json();
    } catch (error) {
      const message = (error && error.message) || 'Não foi possível concluir.';
      // Sessão do Desenvolvedor vencida, chave da tela trocada ou JARVIS reiniciado: volta para a senha.
      if (path !== '/dev/login' && error && (error.status === 401 || error.status === 503 || (error.status === 403 && /Entre na área/.test(message)))) {
        forgetDeveloper('A área Desenvolvedor RMD foi fechada por segurança. Digite a senha de novo.');
      } else if (path === '/dev/login') {
        devNotice = message;
      }
      ctx.respond(message, 'bad');
      return null;
    }
  }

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
    celular(body) {
      return renderCelular(body);
    },
    casa(body) {
      return renderCasa(body);
    },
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
      return renderAgenda(body);
    },

    // ---------------- AJUSTES ----------------
    ajustes(body, options = {}) {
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

      // voz de resposta e velocidade
      const voiceSelect = h('select', { class: 'field', 'aria-label': 'Voz de resposta', style: 'max-width:420px' });
      const fillVoices = () => {
        const brain = ctx.brain();
        voiceSelect.replaceChildren(
          h('option', { value: 'auto', text: brain.configurada
            ? 'Automática: Gemini · Charon (padrão do JARVIS)'
            : 'Automática: Gemini · Charon quando houver a chave (agora: Windows)' }),
          h('option', { value: 'sistema', text: 'Windows · voz masculina automática (ex.: Antonio)' }));
        for (const v of ctx.systemVoices()) voiceSelect.append(h('option', { value: 'sistema:' + v.name, text: 'Windows · ' + v.name.replace(/^Microsoft\s+/, '') }));
        for (const name of GEMINI_VOICES) {
          voiceSelect.append(h('option', { value: 'gemini:' + name, disabled: !brain.configurada,
            text: 'Gemini · ' + name + ' (' + GEMINI_VOICE_NOTES[name] + ')' + (brain.configurada ? '' : ' · precisa da chave') }));
        }
        voiceSelect.value = [...voiceSelect.options].some(o => o.value === ctx.prefs().voice) ? ctx.prefs().voice : 'auto';
      };
      fillVoices();
      if ('speechSynthesis' in window) speechSynthesis.addEventListener('voiceschanged', fillVoices, { once: true });
      const onBrain = () => { if (voiceSelect.isConnected) fillVoices(); else document.removeEventListener('jarvis:brain', onBrain); };
      document.addEventListener('jarvis:brain', onBrain);
      voiceSelect.addEventListener('change', () => ctx.savePrefs({ voice: voiceSelect.value }));
      const rateOut = h('span', { class: 'muted', text: ' ' + prefs.rate.toFixed(2).replace('.', ',') + 'x' });
      const rate = h('input', { type: 'range', min: '0.7', max: '1.3', step: '0.05', value: String(prefs.rate), 'aria-label': 'Velocidade da fala', style: 'width:220px' });
      rate.addEventListener('input', () => { ctx.savePrefs({ rate: +rate.value }); rateOut.textContent = ' ' + (+rate.value).toFixed(2).replace('.', ',') + 'x'; });

      const devBox = h('div', { class: 'group dev-area' });

      const memoryBox = h('div', { class: 'group' });
      body.append(
        h('div', { class: 'group' }, h('div', { class: 'group-title', text: 'TEMA' }), seg),
        h('div', { class: 'group' }, h('div', { class: 'group-title', text: 'NOME DA EMPRESA' }), company),
        h('div', { class: 'group' }, h('div', { class: 'group-title', text: 'VOZ DO JARVIS' }),
          h('div', { style: 'display:grid;gap:10px' },
            voiceSelect,
            h('label', { class: 'toggle' }, 'Velocidade', rate, rateOut),
            h('div', {}, h('button', { class: 'hbtn hbtn-sm', type: 'button', text: '▶ OUVIR EXEMPLO', onclick: () => ctx.sampleVoice() })),
            h('p', { class: 'hint', text: 'Todas as vozes são vozes prontas de computador, em português do Brasil. Nenhuma imita um ator ou uma pessoa real.' }))),
        h('div', { class: 'group' }, h('div', { class: 'group-title', text: 'ESCUTA E COMPORTAMENTO' }),
          h('div', { style: 'display:grid;gap:10px' },
            toggle('wake', 'Só responder quando eu disser "Jarvis"', '(recomendado: evita que ele responda conversas da sala)'),
            toggle('speak', 'Responder em voz alta', ctx.canSpeak() ? '' : '(não disponível neste navegador)'),
            toggle('fullscreen', 'Entrar em tela cheia ao autorizar'),
            toggle('calm', 'Animações reduzidas'))),
        memoryBox,
        devBox,
        h('p', { class: 'hint', text: 'Estas preferências ficam salvas neste computador. A chave de acesso nunca é salva.' }));
      renderMemory(memoryBox);
      // Pelo botão DESENVOLVEDOR RMD do alto da tela, esta área vem primeiro e já com o cursor na senha.
      if (options.dev) body.prepend(devBox);
      renderDeveloper(devBox);
      if (options.dev) setTimeout(() => { devBox.scrollIntoView({ block: 'start' }); const f = devBox.querySelector('input'); if (f) f.focus(); }, 50);
    },
  };

  // ---------------- MEMÓRIA ----------------
  // ---------------- LEMBRETES E DESPERTADORES ----------------
  function renderAgenda(body) {
    const lista = h('div', { class: 'agenda-lista' });
    async function atualizar() {
      const r = await ctx.call('/agenda', { label: 'Lembretes', kind: 'background' });
      if (!r) return;
      const e = await r.json();
      const itens = e.proximos || [];
      if (!itens.length) { lista.replaceChildren(h('p', { class: 'hint', text: 'Nenhum lembrete marcado. Diga, por exemplo: “Jarvis, me acorda amanhã às 6h30” ou “me lembra daqui a 20 minutos de tirar o bolo”.' })); return; }
      lista.replaceChildren(...itens.map(i => h('div', { class: 'row', style: 'justify-content:space-between;gap:10px;margin:6px 0' },
        h('span', { class: 'readout', text: i.descricao }),
        h('button', { class: 'hbtn hbtn-danger', type: 'button', text: 'CANCELAR', onclick: async () => {
          if (await ctx.act('/agenda/cancelar', { id: i.id }, 'Cancelar lembrete')) atualizar();
        } }))));
    }
    body.append(h('div', { class: 'group', style: 'margin-top:18px' }, h('div', { class: 'group-title', text: 'LEMBRETES E DESPERTADORES' }), lista,
      h('p', { class: 'hint', text: 'Na hora, o JARVIS toca o alarme, fala o lembrete, mostra o botão PARAR e avisa o celular conectado. O computador precisa estar ligado (se estiver dormindo, avisa assim que acordar).' })));
    atualizar();
    const t = setInterval(atualizar, 15000);
    return () => clearInterval(t);
  }

  // ---------------- CELULAR (ponte com o JARVIS do celular) ----------------
  function renderCelular(body) {
    const status = h('span', { class: 'readout', text: 'verificando…' });
    const qrBox = h('div', { class: 'qr-box', style: 'display:none;background:#fff;padding:12px;border-radius:14px;width:260px;margin:12px 0' });
    const dica = h('p', { class: 'hint', text: 'AUTOMÁTICO (sem QR): com o celular ou tablet no mesmo Wi-Fi deste computador, abra no aparelho Menu › Computador › CONECTAR AUTOMÁTICO. Aqui aparece o pedido com um código: confira se é o mesmo do aparelho e toque em PERMITIR. Pelo QR: toque em MOSTRAR QR CODE e, no aparelho, LER QR CODE DO COMPUTADOR. Celular e tablet podem ficar conectados juntos. Depois funciona em casa e fora de casa, pela internet, com tudo cifrado.' });
    const auto = h('span', { class: 'readout', text: '' });
    let timer = null;
    async function atualizar() {
      const r = await ctx.call('/ponte/estado', { label: 'Estado do celular', kind: 'background' });
      if (!r) return;
      const e = await r.json();
      status.textContent = !e.pareado ? 'NENHUM APARELHO CONECTADO'
        : (e.celular_ativo ? 'APARELHO USANDO AGORA' : 'CELULAR/TABLET CONECTADO') + ' · ' +
          (e.online ? 'ONLINE (em casa e fora)' : e.tunel === 'baixando' ? 'PREPARANDO A LIGAÇÃO…' : e.tunel === 'falhou' ? 'SEM INTERNET, TENTANDO DE NOVO' : 'LIGANDO…');
      desligar.hidden = !e.pareado;
      teste.hidden = !e.pareado;
      trocar.hidden = !e.pareado;
      const p = await ctx.call('/ponte/pedidos', { label: 'Emparelhamento automático', kind: 'background' });
      if (p) { const d = await p.json(); auto.textContent = d.ouvindo ? 'EMPARELHAMENTO AUTOMÁTICO ATIVO · esperando aparelhos do mesmo Wi-Fi' : 'EMPARELHAMENTO AUTOMÁTICO LIGANDO… (precisa de internet)'; }
    }
    async function conectar(novo = false) {
      const r = await ctx.call('/ponte/parear', { method: 'POST', body: { novo }, label: novo ? 'Trocar a chave dos aparelhos' : 'Mostrar o QR Code', kind: 'action' });
      if (!r) return;
      const data = await r.json();
      const doc = new DOMParser().parseFromString(data.svg, 'image/svg+xml');
      const svg = doc.documentElement;
      svg.setAttribute('width', '236'); svg.setAttribute('height', '236');
      qrBox.replaceChildren(svg);
      qrBox.style.display = 'block';
      ctx.log(novo ? 'Chave nova criada: os aparelhos conectados antes precisam se conectar de novo.' : 'QR Code na tela: leia no celular ou no tablet.', 'ok');
      atualizar();
    }
    const conectarBtn = h('button', { class: 'hbtn hbtn-prime', type: 'button', text: 'MOSTRAR QR CODE', onclick: () => conectar(false) });
    const trocar = h('button', { class: 'hbtn', type: 'button', text: 'TROCAR A CHAVE', hidden: true, onclick: async () => {
      if (await ctx.confirm('TROCAR A CHAVE', 'Todos os aparelhos conectados deixam de mandar neste computador até se conectarem de novo.', 'TROCAR')) conectar(true);
    } });
    const desligar = h('button', { class: 'hbtn hbtn-danger', type: 'button', text: 'DESCONECTAR TODOS', hidden: true, onclick: async () => {
      if (await ctx.act('/ponte/desparear', undefined, 'Desconectar celular e tablet')) { qrBox.style.display = 'none'; atualizar(); }
    } });
    const teste = h('button', { class: 'hbtn', type: 'button', text: 'MANDAR AVISO DE TESTE', hidden: true, onclick: () =>
      ctx.act('/ponte/aviso', { titulo: 'JARVIS', texto: 'Teste: o computador está falando com o seu celular.' }, 'Aviso de teste para o celular') });
    body.append(
      h('div', { class: 'group', style: 'margin-top:18px' }, h('div', { class: 'group-title', text: 'CELULAR E TABLET' }),
        h('div', { class: 'row' }, status),
        h('div', { class: 'row' }, auto),
        h('div', { class: 'row', style: 'margin-top:10px' }, conectarBtn, teste, trocar, desligar),
        qrBox, dica));
    atualizar();
    timer = setInterval(atualizar, 5000);
    return () => clearInterval(timer);
  }

  function renderCasa(body) {
    const status = h('span', { class: 'readout', text: 'verificando a central…' });
    const grade = h('div', { class: 'casa-grade' });
    const dica = h('p', { class: 'hint', text: 'Toque numa luz para acender ou apagar. Por voz: "JARVIS, apaga as luzes", "acende a luz da sala", "o que está aceso?". No celular: Menu › Computador › CASA.' });
    let timer = null;
    let ocupado = false;
    function desenhar(e) {
      conectarBtn.textContent = e.ligada ? 'RECONECTAR A CENTRAL' : 'CONECTAR A CENTRAL';
      conectarBtn.classList.toggle('hbtn-prime', !e.ligada || !e.online);
      desconectarBtn.hidden = !e.ligada;
      todas.hidden = !(e.ligada && e.online);
      if (!e.ligada) {
        status.textContent = 'CASA AINDA NÃO CONECTADA AO JARVIS · toque em CONECTAR A CENTRAL';
        grade.replaceChildren();
        return;
      }
      if (!e.online) {
        status.textContent = 'CENTRAL DA CASA SEM RESPOSTA · ' + (e.motivo || '') + ' · tentando de novo';
        grade.replaceChildren();
        return;
      }
      const pr = e.presenca || {};
      quem.textContent = 'VOCÊ (CELULAR): ' + (pr.texto || 'sem notícia do celular').toUpperCase();
      quem.style.color = pr.em_casa === true ? 'rgb(61,255,168)' : pr.em_casa === false ? 'rgb(255,181,71)' : '';
      const acesos = e.dispositivos.filter(d => d.ligado).length;
      status.textContent = 'CENTRAL CONECTADA · ' + (acesos ? acesos + ' ACESO' + (acesos > 1 ? 'S' : '') : 'TUDO APAGADO') + (e.caminho ? ' · caminho: ' + e.caminho : '');
      grade.replaceChildren(...e.dispositivos.map(d => h('button', {
        class: 'casa-luz' + (d.ligado ? ' on' : '') + (d.disponivel ? '' : ' off-line'), type: 'button', disabled: !d.disponivel,
        'aria-pressed': String(d.ligado), 'aria-label': (d.ligado ? 'Apagar ' : 'Acender ') + d.nome,
        onclick: () => comandar('/casa/comando', { id: d.id, acao: 'alternar' }, (d.ligado ? 'Apagar ' : 'Acender ') + d.nome),
      }, icon(ICONS.luz), h('span', { class: 'casa-nome', text: d.nome }),
         h('span', { class: 'casa-sub', text: (d.comodo && d.comodo !== d.nome ? d.comodo + ' · ' : '') + (d.disponivel ? (d.ligado ? 'ACESA' : 'APAGADA') : 'SEM RESPOSTA') }))));
    }
    async function atualizar() {
      if (ocupado) return;
      const r = await ctx.call('/casa', { label: 'Estado da casa', kind: 'background' });
      if (r) desenhar(await r.json());
    }
    async function comandar(caminho, corpo, rotulo) {
      ocupado = true;
      try {
        const r = await ctx.call(caminho, { method: 'POST', body: corpo, label: rotulo, kind: 'action' });
        if (r) { desenhar(await r.json()); ctx.log(rotulo + ': feito.', 'ok'); }
      } finally { ocupado = false; }
    }
    const conectarBtn = h('button', { class: 'hbtn hbtn-prime', type: 'button', text: 'CONECTAR A CENTRAL', onclick: () => {
      status.textContent = 'CONECTANDO A CENTRAL…';
      comandar('/casa/conectar', undefined, 'Conectar a central da casa');
    } });
    const desconectarBtn = h('button', { class: 'hbtn hbtn-danger', type: 'button', text: 'DESCONECTAR A CENTRAL', hidden: true, onclick: async () => {
      if (await ctx.confirm('DESCONECTAR A CENTRAL', 'O JARVIS deixa de comandar as luzes até a central ser conectada de novo.', 'DESCONECTAR'))
        comandar('/casa/desconectar', undefined, 'Desconectar a central da casa');
    } });
    const quem = h('span', { class: 'readout', text: '' });
    const todas = h('div', { class: 'row', style: 'margin-top:10px', hidden: true },
      h('button', { class: 'hbtn hbtn-prime', type: 'button', text: 'ACENDER TODAS', onclick: () => comandar('/casa/todas', { acao: 'ligar' }, 'Acender todas as luzes') }),
      h('button', { class: 'hbtn', type: 'button', text: 'APAGAR TODAS', onclick: () => comandar('/casa/todas', { acao: 'desligar' }, 'Apagar todas as luzes') }));
    body.append(
      h('div', { class: 'group', style: 'margin-top:6px' }, h('div', { class: 'group-title', text: 'CONEXÃO DA CENTRAL' }),
        h('div', { class: 'row' }, status),
        h('div', { class: 'row', style: 'margin-top:10px' }, conectarBtn, desconectarBtn),
        h('p', { class: 'hint', text: 'CONECTAR A CENTRAL cria sozinho a chave do Home Assistant usando o RM Automação deste computador (nada para digitar). Se o Wi-Fi da central cair, o JARVIS usa um caminho interno do próprio computador.' })),
      h('div', { class: 'group', style: 'margin-top:14px' }, h('div', { class: 'group-title', text: 'LUZES' }),
        todas, grade, dica),
      h('div', { class: 'group', style: 'margin-top:14px' }, h('div', { class: 'group-title', text: 'VIGIA DA CASA' }),
        h('div', { class: 'row' }, quem),
        h('p', { class: 'hint', text: 'O celular avisa quando você sai ou chega (pela internet de casa). Se você sair com luz acesa, ou se uma luz acender com você fora, chega um aviso no celular com o botão APAGAR AS LUZES.' })),
      h('div', { class: 'group', style: 'margin-top:14px' }, h('div', { class: 'group-title', text: 'CELULAR E TABLET' }),
        h('p', { class: 'hint', text: 'Para usar a casa no celular ou tablet, conecte o aparelho no botão CELULAR deste painel (automático pelo Wi-Fi ou por QR Code).' })));
    atualizar();
    timer = setInterval(atualizar, 4000);
    return () => clearInterval(timer);
  }

  async function renderMemory(box) {
    box.replaceChildren(h('div', { class: 'group-title', text: 'MEMÓRIA DO JARVIS' }), h('p', { class: 'hint', text: 'Carregando…' }));
    let data = null;
    try { data = await (await ctx.api('/memoria', { label: 'Memória', kind: 'background' })).json(); } catch (_) { data = null; }
    box.replaceChildren(h('div', { class: 'group-title', text: 'MEMÓRIA DO JARVIS' }));
    if (!data || !data.ativa) { box.append(h('p', { class: 'hint', text: 'A memória não pôde ser aberta neste computador agora.' })); return; }
    box.append(h('p', { class: 'hint', text: 'Fica guardada só neste computador, protegida pelo Windows, e continua depois de fechar o JARVIS. '
      + 'Para guardar, diga: "Jarvis, lembre que…". Para tirar: "Jarvis, esqueça…". Senhas e números de documento nunca são guardados.' }));
    box.append(h('p', { class: 'hint', text: 'Conversa recente guardada: ' + data.conversa + (data.conversa === 1 ? ' troca.' : ' trocas.') }));
    const list = h('div', { style: 'display:grid;gap:6px' });
    if (!data.fatos.length) list.append(h('p', { class: 'hint', text: 'Ainda não há lembranças guardadas.' }));
    data.fatos.forEach((fato, i) => list.append(h('div', { class: 'row', style: 'display:flex;gap:10px;align-items:center' },
      h('span', { text: '• ' + fato, style: 'flex:1' }),
      h('button', { class: 'hbtn hbtn-sm', type: 'button', text: 'ESQUECER', onclick: async () => {
        await ctx.call('/memoria/' + i, { method: 'DELETE', label: 'Esquecer uma lembrança', kind: 'read' });
        await ctx.reloadBrain();
        renderMemory(box);
      } }))));
    const novo = h('input', { class: 'field', type: 'text', maxlength: '200', 'aria-label': 'Nova lembrança', placeholder: 'ex.: meu filho se chama…', style: 'flex:1;min-width:220px' });
    const add = async () => {
      const texto = novo.value.trim();
      if (texto.length < 3) { novo.focus(); return; }
      if (await ctx.call('/memoria', { method: 'POST', body: { texto }, label: 'Guardar na memória', kind: 'read' })) {
        novo.value = '';
        await ctx.reloadBrain();
        renderMemory(box);
      }
    };
    novo.addEventListener('keydown', e => { if (e.key === 'Enter') { e.preventDefault(); add(); } });
    box.append(list,
      h('div', { class: 'row', style: 'display:flex;gap:10px;align-items:center;flex-wrap:wrap' }, novo,
        h('button', { class: 'hbtn hbtn-sm', type: 'button', text: 'GUARDAR', onclick: add }),
        h('button', { class: 'hbtn hbtn-sm hbtn-danger', type: 'button', text: 'APAGAR TUDO', onclick: async () => {
          if (!await ctx.confirm('APAGAR A MEMÓRIA', 'O JARVIS esquece tudo o que guardou e a conversa recente.', 'APAGAR')) return;
          await ctx.call('/memoria', { method: 'DELETE', label: 'Apagar a memória', kind: 'read' });
          await ctx.reloadBrain();
          renderMemory(box);
        } })));
  }

  // ---------------- DESENVOLVEDOR RMD ----------------
  function renderDeveloper(box) {
    devBoxRef = box;
    box.replaceChildren(h('div', { class: 'group-title', text: 'DESENVOLVEDOR RMD' }));
    if (!dev) {
      const pass = secretInput({ maxlength: '64', 'aria-label': 'Senha do Desenvolvedor RMD', style: 'width:240px' });
      const notice = h('p', { class: 'hint dev-notice', role: 'status', text: devNotice });
      const enter = async () => {
        if (!pass.value) { pass.focus(); return; }
        devNotice = '';
        notice.textContent = 'Conferindo…';
        const data = await devCall('/dev/login', 'POST', { senha: pass.value }, 'Entrar no Desenvolvedor RMD');
        pass.value = '';
        if (!data) { notice.textContent = devNotice; pass.focus(); return; }
        dev = data.dev;
        devNotice = '';
        ctx.log('Área Desenvolvedor RMD aberta.', 'info');
        renderDeveloper(box);
      };
      pass.addEventListener('keydown', e => { if (e.key === 'Enter') { e.preventDefault(); enter(); } });
      box.append(
        h('p', { class: 'hint', text: 'Configurações por cliente: inteligência (Gemini), ações permitidas e módulos. Protegido por senha.' }),
        h('div', { class: 'row', style: 'display:flex;gap:10px;align-items:center;flex-wrap:wrap' },
          h('label', { class: 'toggle' }, 'Senha', pass),
          h('button', { class: 'hbtn hbtn-sm', type: 'button', text: 'ENTRAR', onclick: enter })),
        notice);
      // Se algo tiver enchido o campo sozinho, ele começa vazio.
      setTimeout(() => { if (document.activeElement !== pass) pass.value = ''; }, 0);
      return;
    }
    box.append(h('p', { class: 'hint', text: 'Carregando…' }));
    devCall('/dev/ajustes').then(data => {
      if (data) { drawDeveloper(box, data); return; }
      // Qualquer falha ao abrir: volta para a senha em vez de ficar em "Carregando…".
      forgetDeveloper(devNotice || 'Não consegui abrir a área agora. Digite a senha de novo.');
    });
  }

  function drawDeveloper(box, data) {
    const cfg = data.ajustes;
    box.replaceChildren(h('div', { class: 'group-title', text: 'DESENVOLVEDOR RMD' }));
    const save = async change => {
      const result = await devCall('/dev/ajustes', 'PUT', change, 'Salvar ajustes do Desenvolvedor RMD');
      if (result) { ctx.log('Ajustes do Desenvolvedor RMD salvos.', 'ok'); await ctx.reloadBrain(); }
      return result;
    };
    const textField = (key, label, max = 40) => {
      const input = h('input', { class: 'field', type: 'text', maxlength: String(max), value: cfg[key] || '', 'aria-label': label, style: 'width:300px' });
      input.addEventListener('change', () => save({ [key]: input.value }));
      return h('label', { class: 'toggle' }, h('span', { text: label, style: 'min-width:170px' }), input);
    };

    // chave do Gemini
    const status = h('span', { class: data.gemini_configurada ? '' : 'muted',
      text: data.gemini_configurada ? '✓ Guardada com proteção do Windows' : 'Ainda não configurada' });
    const key = secretInput({ maxlength: '200', 'aria-label': 'Chave do Gemini', style: 'max-width:360px' });
    const result = h('p', { class: 'hint' });
    const keyGroup = h('div', { class: 'row', style: 'display:grid;gap:8px' },
      h('div', { class: 'group-title', text: 'CHAVE DO GEMINI' }), status,
      h('div', { style: 'display:flex;gap:8px;flex-wrap:wrap;align-items:center' }, key,
        h('button', { class: 'hbtn hbtn-sm', type: 'button', text: data.gemini_configurada ? 'TROCAR CHAVE' : 'GUARDAR CHAVE', onclick: async () => {
          const value = key.value.trim();
          key.value = '';
          if (!value) { ctx.respond('Cole a chave do Gemini no campo antes de guardar.', 'bad'); return; }
          if (await devCall('/dev/gemini-chave', 'POST', { chave: value }, 'Guardar a chave do Gemini')) {
            ctx.respond('Chave guardada com a proteção do Windows, senhor. Ela não aparece mais na tela.');
            await ctx.reloadBrain();
            renderDeveloper(box);
          }
        } }),
        h('button', { class: 'hbtn hbtn-sm', type: 'button', text: 'TESTAR', onclick: async () => {
          result.textContent = 'Testando…';
          const test = await devCall('/dev/gemini-teste', 'POST', undefined, 'Testar o Gemini');
          result.textContent = test ? (test.ok
            ? '✓ Funcionando (' + test.modelo + '). Resposta: ' + test.mensagem
            : '✗ ' + test.mensagem + (test.detalhe ? ' Motivo técnico: ' + test.detalhe : '') + ' (modelo ' + test.modelo + ')') : '';
        } }),
        data.gemini_configurada ? h('button', { class: 'hbtn hbtn-sm hbtn-danger', type: 'button', text: 'APAGAR', onclick: async () => {
          if (!await ctx.confirm('APAGAR A CHAVE DO GEMINI', 'O JARVIS volta a usar só os comandos fixos até uma nova chave ser guardada.', 'APAGAR')) return;
          if (await devCall('/dev/gemini-chave', 'DELETE', undefined, 'Apagar a chave do Gemini')) { await ctx.reloadBrain(); renderDeveloper(box); }
        } }) : null),
      result,
      h('p', { class: 'hint', text: 'A chave fica guardada só neste computador, protegida pelo Windows. Ela nunca é mostrada de novo, nem vai para o código.' }));

    // voz reserva (Azure)
    const azKey = secretInput({ maxlength: '200', 'aria-label': 'Chave do Azure', style: 'max-width:360px' });
    const azResult = h('p', { class: 'hint' });
    const azVoice = h('select', { class: 'field', 'aria-label': 'Voz reserva', style: 'max-width:300px' },
      data.vozes_azure.map(v => h('option', { value: v, text: v.slice(6).replace('Neural', '') })));
    azVoice.value = cfg.azure_voz;
    azVoice.addEventListener('change', () => save({ azure_voz: azVoice.value }));
    const azureGroup = h('div', { class: 'row', style: 'display:grid;gap:8px' },
      h('div', { class: 'group-title', text: 'VOZ RESERVA (AZURE)' }),
      h('span', { class: data.azure_configurada ? '' : 'muted', text: data.azure_configurada ? '✓ Guardada com proteção do Windows' : 'Ainda não configurada' }),
      h('div', { style: 'display:flex;gap:8px;flex-wrap:wrap;align-items:center' }, azKey,
        h('button', { class: 'hbtn hbtn-sm', type: 'button', text: data.azure_configurada ? 'TROCAR CHAVE' : 'GUARDAR CHAVE', onclick: async () => {
          const value = azKey.value.trim();
          azKey.value = '';
          if (!value) { ctx.respond('Cole a chave do Azure no campo antes de guardar.', 'bad'); return; }
          if (await devCall('/dev/azure-chave', 'POST', { chave: value }, 'Guardar a chave do Azure')) {
            ctx.respond('Voz reserva guardada, senhor.');
            renderDeveloper(box);
          }
        } }),
        data.azure_configurada ? h('button', { class: 'hbtn hbtn-sm', type: 'button', text: 'OUVIR', onclick: async () => {
          azResult.textContent = 'Testando…';
          try {
            const blob = await (await ctx.api('/dev/azure-teste', { method: 'POST', headers: devHeaders(), label: 'Ouvir a voz reserva' })).blob();
            const som = new Audio(URL.createObjectURL(blob));
            som.onended = () => URL.revokeObjectURL(som.src);
            await som.play();
            azResult.textContent = '✓ Voz reserva funcionando.';
          } catch (error) { azResult.textContent = '✗ ' + error.message; }
        } }) : null,
        data.azure_configurada ? h('button', { class: 'hbtn hbtn-sm hbtn-danger', type: 'button', text: 'APAGAR', onclick: async () => {
          if (await devCall('/dev/azure-chave', 'DELETE', undefined, 'Apagar a chave do Azure')) renderDeveloper(box);
        } }) : null),
      azResult,
      textField('azure_regiao', 'Região do Azure', 30),
      h('label', { class: 'toggle' }, h('span', { text: 'Voz reserva', style: 'min-width:170px' }), azVoice),
      h('p', { class: 'hint', text: 'Entra sozinha quando acaba o limite dos três modelos de voz do Gemini, no lugar da voz do Windows.' }));

    const actions = h('div', { style: 'display:grid;grid-template-columns:repeat(auto-fill,minmax(240px,1fr));gap:8px' },
      data.acoes_disponiveis.map(name => {
        const box2 = h('input', { type: 'checkbox' });
        box2.checked = !!cfg.acoes[name];
        box2.addEventListener('change', () => save({ acoes: { [name]: box2.checked } }));
        return h('label', { class: 'toggle' }, box2, ACTION_LABELS[name] || name);
      }));
    const mods = h('div', { style: 'display:grid;grid-template-columns:repeat(auto-fill,minmax(160px,1fr));gap:8px' },
      data.modulos_disponiveis.map(name => {
        const box2 = h('input', { type: 'checkbox', disabled: name === 'ajustes' });
        box2.checked = cfg.modulos_visiveis.includes(name);
        box2.addEventListener('change', () => {
          const list = data.modulos_disponiveis.filter(m => (m === name ? box2.checked : cfg.modulos_visiveis.includes(m)));
          cfg.modulos_visiveis = list;
          save({ modulos_visiveis: list });
        });
        return h('label', { class: 'toggle' }, box2, MODULE_LABELS[name] || name);
      }));

    const modelSel = (key2, label, options) => {
      const sel = h('select', { class: 'field', 'aria-label': label, style: 'max-width:300px' },
        options.map(([v, t]) => h('option', { value: v, text: t })));
      if (![...sel.options].some(o => o.value === cfg[key2])) sel.append(h('option', { value: cfg[key2], text: cfg[key2] }));
      sel.value = cfg[key2];
      sel.addEventListener('change', () => save({ [key2]: sel.value }));
      return h('label', { class: 'toggle' }, h('span', { text: label, style: 'min-width:170px' }), sel);
    };

    // trocar senha
    const current = secretInput({ maxlength: '64', 'aria-label': 'Senha atual', style: 'width:200px' });
    const fresh = secretInput({ maxlength: '64', 'aria-label': 'Nova senha', style: 'width:200px' });
    const again = secretInput({ maxlength: '64', 'aria-label': 'Repetir a nova senha', style: 'width:200px' });
    const changePass = async () => {
      if (fresh.value.length < 4) { ctx.respond('A nova senha precisa ter pelo menos 4 caracteres.', 'bad'); return; }
      if (fresh.value !== again.value) { ctx.respond('As duas senhas novas não são iguais.', 'bad'); return; }
      const ok = await devCall('/dev/senha', 'POST', { atual: current.value, nova: fresh.value }, 'Trocar a senha do Desenvolvedor RMD');
      current.value = fresh.value = again.value = '';
      if (ok) ctx.respond('Senha do Desenvolvedor RMD trocada.');
    };

    box.append(
      data.senha_inicial ? h('p', { class: 'hint', text: 'A senha ainda é a inicial. Troque por uma senha sua no fim desta área.' }) : null,
      keyGroup,
      azureGroup,
      h('div', { class: 'row', style: 'display:grid;gap:8px' }, h('div', { class: 'group-title', text: 'INTELIGÊNCIA' }),
        modelSel('modelo_ia', 'Modelo de conversa', [['gemini-3.8-flash', 'Gemini 3.8 Flash (padrão)'], ['gemini-3.6-flash', 'Gemini 3.6 Flash'], ['gemini-3.5-flash-lite', 'Gemini 3.5 Flash-Lite (mais barato)']]),
        modelSel('modelo_voz', 'Modelo de voz', [['gemini-3.8-flash-tts', 'Gemini 3.8 Flash TTS'], ['gemini-3.8-flash-lite-tts', 'Gemini 3.8 Flash-Lite TTS'], ['gemini-3.1-flash-tts-preview', 'Gemini 3.1 Flash TTS']]),
        h('p', { class: 'hint', text: 'Quando o limite de um modelo de voz acaba, o JARVIS passa sozinho para o próximo, com a mesma voz.' }),
        textField('tratamento', 'Como chamar o usuário'),
        textField('nome_usuario', 'Nome do usuário')),
      h('div', { class: 'row', style: 'display:grid;gap:8px' }, h('div', { class: 'group-title', text: 'CLIENTE' }),
        textField('empresa', 'Empresa do cliente', 40)),
      h('div', { class: 'row' }, h('div', { class: 'group-title', text: 'AÇÕES QUE A INTELIGÊNCIA PODE FAZER' }), actions,
        h('p', { class: 'hint', text: 'Digitar e teclas que apagam ou enviam sempre pedem confirmação por voz ("sim" ou "não").' })),
      h('div', { class: 'row' }, h('div', { class: 'group-title', text: 'MÓDULOS VISÍVEIS' }), mods),
      h('div', { class: 'row', style: 'display:grid;gap:8px' }, h('div', { class: 'group-title', text: 'TROCAR SENHA' }),
        h('div', { style: 'display:flex;gap:8px;flex-wrap:wrap;align-items:center' },
          h('label', { class: 'toggle' }, 'Atual', current), h('label', { class: 'toggle' }, 'Nova', fresh),
          h('label', { class: 'toggle' }, 'Repetir', again),
          h('button', { class: 'hbtn hbtn-sm', type: 'button', text: 'TROCAR SENHA', onclick: changePass }))),
      h('div', { class: 'row' }, h('button', { class: 'hbtn hbtn-sm', type: 'button', text: 'SAIR DO DESENVOLVEDOR RMD', onclick: async () => { await leaveDeveloper(); renderDeveloper(box); } })));
  }

  async function leaveDeveloper() {
    if (!dev) return;
    try { await ctx.api('/dev/logout', { method: 'POST', label: 'Sair do Desenvolvedor RMD', kind: 'background', headers: devHeaders() }); } catch (_) { /* a sessão já pode ter acabado */ }
    dev = '';
    devNotice = '';
  }

  function setVisible(list) {
    const allowed = Array.isArray(list) ? new Set([...list, 'ajustes']) : null;
    // Ajustes nunca some: é por ele que se entra no Desenvolvedor RMD.
    orbit.querySelectorAll('.node').forEach(node => { node.hidden = !!allowed && node.dataset.module !== 'ajustes' && !allowed.has(node.dataset.module); });
    if (open && allowed && open.id !== 'ajustes' && !allowed.has(open.id)) close();
  }

  return {
    show, close, setVisible, leaveDeveloper,
    // A chave da tela acabou (JARVIS reiniciado ou atualizado): a sessão do Desenvolvedor também acabou.
    forgetDeveloper: () => { dev = ''; devNotice = ''; },
    openDeveloper() { if (open && open.id === 'ajustes') close(); show('ajustes', { dev: true }); },
    isOpen: id => !!open && (!id || open.id === id),
    capture: async () => { show('visao'); return capture(); },
    openFolder: path => { if (open && open.id === 'arquivos') close(); show('arquivos', { path }); },
    reset() { close(); if (state.screenUrl) URL.revokeObjectURL(state.screenUrl); state.screenUrl = null; state.dir = '.'; state.parent = null; },
  };
}
