// JARVIS no tablet: a mesma tela holográfica do JARVIS do computador.
// O desenho (reator, medidores, radar e estilos) vem dos arquivos do computador (pasta ui/);
// os dados e as ações vêm do aplicativo Android pela ponte window.JarvisTablet.
import { createReactor } from './ui/js/reactor.js';
import { createTelemetry, createRadar } from './ui/js/telemetry.js';
import { ICONS } from './ui/js/modules.js';

const $ = id => document.getElementById(id);
const MODO = ((new URLSearchParams(location.search).get('modo')) || (new URLSearchParams(location.search).get('lite') === '1' ? 'lite' : '')).split(',').filter(Boolean);
for (const m of MODO) document.documentElement.classList.add('m-' + m);
if (MODO.includes('lite')) document.documentElement.classList.add('lite');
// Tela em pé ou deitada pelo tamanho real da janela (no Android o "orientation" do CSS pode vir trocado).
function ajustarForma() {
  document.documentElement.style.setProperty('--vw', (innerWidth / 100) + 'px');
  document.documentElement.style.setProperty('--vh', (innerHeight / 100) + 'px');
  const h = document.documentElement.classList;
  const pe = innerHeight >= innerWidth;
  h.toggle('retrato', pe); h.toggle('paisagem', !pe);
  h.toggle('alto', pe && innerHeight >= 1500); h.toggle('estreito', !pe && innerWidth <= 1100);
}
ajustarForma(); addEventListener('resize', ajustarForma);
const hud = $('hud');

const ICONES = {
  ...ICONS,
  controle: 'M7 2h10a2 2 0 0 1 2 2v16a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2zM10 19h4',
  computador: 'M3 4h18v12H3zM8 20h8M12 16v4',
  apps: ICONS.programas,
  local: 'M12 21s-7-6.2-7-11.5A7 7 0 0 1 19 9.5C19 14.8 12 21 12 21zM12 7a2.5 2.5 0 1 0 0 5a2.5 2.5 0 0 0 0-5z',
  atualizacoes: 'M12 3v12M7 10l5 5 5-5M4 19h16',
  diagnostico: 'M3 12h4l2-5 4 10 2-5h6',
  desenvolvedor: 'M8 9l-4 3 4 3M16 9l4 3-4 3M14 5l-4 14',
  conversa: 'M4 5h16v11H8l-4 4z',
};

// ---------------- ponte com o aplicativo ----------------
const ponte = window.JarvisTablet || demoBridge();
function estado() {
  try { return JSON.parse(ponte.estado()); } catch { return null; }
}

// ---------------- desenho ----------------
const reactor = createReactor($('reactor'), $('reactor-energy'), hud);
const telemetry = createTelemetry(hud);
createRadar($('radar'), hud, telemetry);
startParticles($('particles'));

function hexOutline() {
  const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
  svg.setAttribute('viewBox', '0 0 100 100'); svg.setAttribute('class', 'hex-line'); svg.setAttribute('preserveAspectRatio', 'none');
  const poly = document.createElementNS('http://www.w3.org/2000/svg', 'polygon');
  poly.setAttribute('points', '25,3 75,3 100,50 75,97 25,97 0,50'); svg.append(poly);
  return svg;
}
function icon(path) {
  const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
  svg.setAttribute('viewBox', '0 0 24 24'); svg.setAttribute('class', 'ico');
  const p = document.createElementNS('http://www.w3.org/2000/svg', 'path'); p.setAttribute('d', path || ICONS.ajustes); svg.append(p);
  return svg;
}

let orbitKey = '';
function renderOrbit(mods) {
  const key = JSON.stringify(mods);
  if (key === orbitKey) return;
  orbitKey = key;
  const orbit = $('orbit');
  orbit.replaceChildren();
  mods.forEach((m, i) => {
    const angle = (270 + i * 360 / mods.length) % 360;
    const node = document.createElement('button');
    node.className = 'node'; node.type = 'button'; node.dataset.module = m.id;
    node.style.setProperty('--a', angle + 'deg');
    node.setAttribute('aria-label', 'Abrir ' + m.label);
    const hex = document.createElement('span'); hex.className = 'hex';
    const lbl = document.createElement('span'); lbl.className = 'lbl'; lbl.textContent = m.label;
    node.append(hex, hexOutline(), icon(ICONES[m.id]), lbl);
    if (m.badge) { const b = document.createElement('span'); b.className = 'badge'; b.textContent = m.badge; node.append(b); }
    node.addEventListener('click', () => { reactor.ripple && reactor.ripple(); ponte.abrir(m.id); });
    orbit.append(node);
  });
}

const STATE_LABEL = { standby: 'em espera', listening: 'ouvindo você', thinking: 'pensando', speaking: 'respondendo', executing: 'executando', alert: 'atenção' };
let lastState = '';
function renderState(s, sub) {
  if (s !== lastState) {
    lastState = s;
    hud.dataset.state = s;
    reactor.setState(s);
    document.querySelectorAll('#state-steps li').forEach(li => li.classList.toggle('on', li.dataset.s === s));
    $('core-state').textContent = s.toUpperCase();
  }
  $('core-sub').textContent = sub || STATE_LABEL[s] || '';
}

const cache = {};
function changed(key, value) { const v = JSON.stringify(value); if (cache[key] === v) return false; cache[key] = v; return true; }

function renderSubsystems(list) {
  if (!changed('sub', list)) return;
  const ul = $('subsystems'); ul.replaceChildren();
  for (const item of list) {
    const li = document.createElement('li'); li.dataset.s = item.s;
    li.innerHTML = '<span class="dot"></span><span class="name"></span><span class="val"></span><span class="bar"><i></i></span>';
    li.querySelector('.name').textContent = item.nome;
    li.querySelector('.val').textContent = item.val;
    li.querySelector('.bar i').style.setProperty('--v', (item.v || 0) + '%');
    ul.append(li);
  }
}
function renderTranscript(lines) {
  if (!changed('lines', lines)) return;
  const box = $('transcript'); box.replaceChildren();
  for (const l of lines.slice(-3)) {
    const p = document.createElement('p');
    const b = document.createElement('b');
    b.textContent = l.k === 'user' ? 'VOCÊ ›' : 'JARVIS ›';
    if (l.k === 'user') p.classList.add('you');
    if (l.k === 'bad') p.classList.add('bad');
    if (l.k === 'ok') p.classList.add('ok');
    if (l.k === 'warn') p.classList.add('warn');
    p.append(b, document.createTextNode(l.t));
    box.append(p);
  }
}
function renderActivity(list) {
  if (!changed('act', list)) return;
  const ol = $('activity'); ol.replaceChildren();
  for (const a of list.slice(0, 12)) {
    const li = document.createElement('li'); li.className = a.ok ? 'ok' : 'bad';
    const t = document.createElement('time'); t.textContent = a.h;
    const s = document.createElement('span'); s.textContent = a.t;
    li.append(t, s); ol.append(li);
  }
}
function renderAlerts(list) {
  if (!changed('alerts', list)) return;
  const ul = $('alerts'); ul.replaceChildren();
  const SEV = { ok: 'OK', info: 'INFO', warn: 'AVISO', bad: 'ERRO' };
  for (const a of list) {
    const li = document.createElement('li'); li.dataset.sev = a.sev;
    const sev = document.createElement('span'); sev.className = 'sev'; sev.textContent = SEV[a.sev] || 'INFO';
    li.append(sev, document.createTextNode(a.t)); ul.append(li);
  }
}

// ---------------- onda do microfone ----------------
const waveHist = new Array(80).fill(0);
function drawWave(level, active) {
  const c = $('wave'), ctx = c.getContext('2d');
  const { width: w, height: h } = c;
  waveHist.push(active ? level : 0); waveHist.shift();
  const rgb = getComputedStyle(hud).getPropertyValue('--sc').trim() || '0, 220, 255';
  ctx.clearRect(0, 0, w, h);
  ctx.strokeStyle = `rgba(${rgb}, .9)`; ctx.lineWidth = 2; ctx.shadowColor = `rgba(${rgb}, .9)`; ctx.shadowBlur = 8;
  ctx.beginPath();
  const t = performance.now() / 260;
  for (let x = 0; x <= w; x += 4) {
    const i = Math.floor(x / w * (waveHist.length - 1));
    const amp = Math.max(1.5, waveHist[i] * h * .42);
    const y = h / 2 + Math.sin(x / 18 + t) * amp * Math.sin(x / w * Math.PI);
    x ? ctx.lineTo(x, y) : ctx.moveTo(x, y);
  }
  ctx.stroke();
}

// ---------------- partículas (igual ao computador) ----------------
function startParticles(canvas) {
  const ctx = canvas.getContext('2d');
  let dots = [];
  function resize() {
    const ratio = Math.min(2, devicePixelRatio || 1);
    canvas.width = Math.round(innerWidth * ratio); canvas.height = Math.round(innerHeight * ratio);
    dots = Array.from({ length: Math.round(innerWidth * innerHeight / 14000) }, () => ({ x: Math.random() * canvas.width, y: Math.random() * canvas.height, z: .2 + Math.random() * .8, v: .05 + Math.random() * .25 }));
  }
  resize(); addEventListener('resize', resize);
  (function frame() {
    const rgb = getComputedStyle(hud).getPropertyValue('--sc').trim() || '0, 220, 255';
    ctx.clearRect(0, 0, canvas.width, canvas.height);
    for (const d of dots) { d.y -= d.v * d.z; if (d.y < -4) { d.y = canvas.height + 4; d.x = Math.random() * canvas.width; } ctx.fillStyle = `rgba(${rgb}, ${(d.z * .45).toFixed(2)})`; ctx.fillRect(d.x, d.y, d.z * 2.2, d.z * 2.2); }
    requestAnimationFrame(frame);
  })();
}

// ---------------- relógio ----------------
function tickClock() {
  const now = new Date();
  $('clock').textContent = now.toLocaleTimeString('pt-BR', { hour12: false });
  $('date').textContent = now.toLocaleDateString('pt-BR', { weekday: 'short', day: '2-digit', month: 'short', year: 'numeric' }).toUpperCase();
}
setInterval(tickClock, 1000); tickClock();

// ---------------- ciclo de atualização ----------------
let lastTel = 0;
let level = 0;
function update() {
  const e = estado();
  if (!e) return;
  if (document.documentElement.dataset.theme !== e.tema) { document.documentElement.dataset.theme = e.tema; setTimeout(() => reactor.refreshColor(), 60); }
  $('company-tag').textContent = (e.empresa || 'RMD').toUpperCase();
  $('version').textContent = 'v' + (e.versao || '');
  renderState(e.estado || 'standby', e.sub);
  renderOrbit(e.modulos || []);
  renderSubsystems(e.subsistemas || []);
  renderTranscript(e.linhas || []);
  renderActivity(e.atividade || []);
  renderAlerts(e.alertas || []);
  $('confirm-inline').hidden = !e.pendente;
  const ouvindo = e.estado === 'listening';
  $('btn-mic').setAttribute('aria-pressed', String(ouvindo));
  $('mic-status').textContent = e.microfone || 'MICROFONE';
  $('brain-status').textContent = e.cerebro || '';
  $('radar-pc').textContent = e.pc || '';
  level = Number(e.nivel) || 0;
  reactor.setAudio(ouvindo ? level : 0, null);
  const t = e.telemetria;
  if (t && Date.now() - lastTel > 1900) {
    lastTel = Date.now();
    telemetry.update({ cpu: { percent: t.bateria, cores: [] }, memory: { percent: t.memoria }, disk: { percent: t.armazenamento },
      network: { received: t.rx, sent: t.tx }, uptime: { system: t.uptime }, time: t.time });
    reactor.setCpu(t.memoria);
  }
}
setInterval(update, 350); update();
(function waveLoop() { drawWave(level, lastState === 'listening' || lastState === 'speaking'); requestAnimationFrame(waveLoop); })();

// ---------------- ações ----------------
$('cmd-form').addEventListener('submit', ev => {
  ev.preventDefault();
  const input = $('cmd'); const text = input.value.trim();
  if (!text) return;
  input.value = ''; input.blur();
  ponte.enviar(text);
});
$('btn-mic').addEventListener('click', () => { reactor.ripple && reactor.ripple(); ponte.falar(); });
$('btn-dev').addEventListener('click', () => ponte.abrir('desenvolvedor'));
$('btn-yes').addEventListener('click', () => ponte.confirmar(true));
$('btn-no').addEventListener('click', () => ponte.confirmar(false));
setTimeout(() => reactor.ignite && reactor.ignite(), 200);
if (window.JarvisTablet && window.JarvisTablet.pronto) window.JarvisTablet.pronto();
// Registro técnico do painel (vai só para o registro do Android, para achar defeitos de tela).
setTimeout(() => {
  try {
    const r = el => { const b = el.getBoundingClientRect(); const cs = getComputedStyle(el); return `${Math.round(b.x)},${Math.round(b.y)},${Math.round(b.width)}x${Math.round(b.height)} op=${cs.opacity} vis=${cs.visibility} cor=${cs.color}`; };
    const sheets = [...document.styleSheets].map(s => { let n = -1; try { n = s.cssRules.length; } catch {} return (s.href || 'inline').split('/').pop() + ':' + n; }).join(' ');
    const mid = document.elementFromPoint(innerWidth / 2, innerHeight / 2);
    const msg = `painel[${MODO.join(',')}]: ${innerWidth}x${innerHeight} tela=${screen.width}x${screen.height} pe=${matchMedia('(orientation: portrait)').matches} doc=${document.documentElement.scrollWidth}x${document.documentElement.scrollHeight} zoom=${visualViewport ? visualViewport.scale.toFixed(2) + '@' + Math.round(visualViewport.offsetLeft) + ',' + Math.round(visualViewport.offsetTop) : '-'} rolagem=${scrollX},${scrollY} classes=${document.documentElement.className} dpr=${devicePixelRatio} tema=${document.documentElement.dataset.theme} css=[${sheets}] fundo=${getComputedStyle(document.body).backgroundImage.slice(0, 80)} hud=${r(hud)} nome=${r(document.querySelector('.ident-name'))} centro=${mid && (mid.id || mid.className)} escuro=${matchMedia('(prefers-color-scheme: dark)').matches} ua=${navigator.userAgent.slice(-60)}`;
    if (window.JarvisTablet && window.JarvisTablet.erro) window.JarvisTablet.erro(msg); else console.log(msg);
  } catch (e) { if (window.JarvisTablet) window.JarvisTablet.erro('diag: ' + e); }
}, 3000);

// ---------------- demonstração (só no navegador, sem o aplicativo) ----------------
function demoBridge() {
  const start = Date.now();
  let rx = 0, tx = 0;
  const linhas = [
    { k: 'jarvis', t: 'Bom dia, senhor. Todos os sistemas operacionais.' },
    { k: 'user', t: 'o que está aceso?' },
    { k: 'ok', t: 'Estão acesos: Meu quarto e Cozinha.' },
  ];
  return {
    estado() {
      rx += 20000 + Math.random() * 90000; tx += 4000 + Math.random() * 20000;
      const fase = Math.floor((Date.now() - start) / 6000) % 4;
      const params = new URLSearchParams(location.search);
      return JSON.stringify({
        tema: params.get('tema') || 'escuro', empresa: 'RMD', versao: '0.5.5',
        estado: params.get('estado') || ['standby', 'listening', 'thinking', 'speaking'][fase],
        modulos: [
          { id: 'visao', label: 'VISÃO' }, { id: 'controle', label: 'CONTROLE' }, { id: 'computador', label: 'COMPUTADOR' },
          { id: 'apps', label: 'APLICATIVOS' }, { id: 'casa', label: 'CASA' }, { id: 'local', label: 'LOCAL' },
          { id: 'atualizacoes', label: 'ATUALIZAR' }, { id: 'ajustes', label: 'AJUSTES' },
        ],
        subsistemas: [
          { nome: 'Voz', val: 'microfone ligado', s: 'live', v: 100 },
          { nome: 'Inteligência', val: 'Gemini ativo', s: 'ok', v: 100 },
          { nome: 'Controle do tablet', val: 'acessibilidade', s: 'ok', v: 80 },
          { nome: 'Computador', val: 'conectado', s: 'ok', v: 100 },
          { nome: 'Casa', val: '2 luzes acesas', s: 'ok', v: 50 },
          { nome: 'Atualizações', val: 'v0.5.5 em dia', s: 'ok', v: 100 },
        ],
        linhas, pendente: false, microfone: 'MICROFONE LIGADO', cerebro: 'INTELIGÊNCIA GEMINI ATIVA', pc: 'PC ONLINE',
        nivel: .3 + Math.random() * .5,
        telemetria: { bateria: 87, memoria: 46, armazenamento: 38, rx, tx, uptime: 3600 * 5 + (Date.now() - start) / 1000, time: Date.now() / 1000 },
        atividade: [
          { h: '02:06:14', t: 'Casa: luzes consultadas', ok: true },
          { h: '02:05:51', t: 'Computador conectado pela ponte', ok: true },
          { h: '02:05:40', t: 'JARVIS iniciado no tablet', ok: true },
        ],
        alertas: [
          { sev: 'ok', t: 'Sessão segura com o computador.' },
          { sev: 'info', t: 'Diga "Jarvis" e o pedido.' },
          { sev: 'warn', t: 'Bateria abaixo de 90%.' },
        ],
      });
    },
    enviar(t) { linhas.push({ k: 'user', t }); },
    falar() {}, abrir(id) { console.log('abrir', id); }, confirmar() {},
  };
}
