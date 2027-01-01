// JARVIS Desktop: liga o ambiente visual às funções reais do agente local.
import { api, apiJson, ping, setToken, clearToken, hasToken, onTasks, onAuthLost, ApiError, redeemTicket } from './api.js';
import { onState, begin, raiseAlert, setListening, setSpeaking, currentState } from './state.js';
import { createReactor } from './reactor.js';
import { createTelemetry, createRadar, formatDuration } from './telemetry.js';
import { createVoice, createSpeaker, createListener } from './voice.js';
import { parseCommand, normalizeUrl, HELP_LINES, chatReply } from './commands.js';
import { createModules } from './modules.js';
import { createWake, confirmationAnswer, createHistory, createVoiceOut } from './brain.js';

// Bilhete de entrada aberto pelo Iniciar-JARVIS (#t=...). É lido e apagado do endereço na hora.
const bootTicket = (() => {
  const match = /^#t=([A-Za-z0-9_-]{20,100})$/.exec(location.hash || '');
  if (location.hash) history.replaceState(null, '', location.pathname);
  return match ? match[1] : '';
})();

const $ = id => document.getElementById(id);
const hud = $('hud');
const root = document.documentElement;

// ---------------- preferências (aparência; a chave nunca entra aqui) ----------------
const PREFS_KEY = 'jarvis.display';
const DEFAULT_PREFS = { theme: 'escuro', company: '', speak: true, calm: false, fullscreen: true, voz2: true, voz3: true, voice: 'auto', rate: 1, wake: true };
function loadPrefs() {
  try {
    const saved = JSON.parse(localStorage.getItem(PREFS_KEY) || '{}');
    const prefs = { ...DEFAULT_PREFS };
    if (['escuro', 'medio', 'claro'].includes(saved.theme)) prefs.theme = saved.theme;
    if (typeof saved.company === 'string') prefs.company = saved.company.slice(0, 60);
    for (const key of ['speak', 'calm', 'fullscreen', 'wake']) if (typeof saved[key] === 'boolean') prefs[key] = saved[key];
    if (typeof saved.voice === 'string' && /^(auto|sistema|sistema:.{1,120}|gemini:[A-Za-z]{3,20})$/.test(saved.voice)) prefs.voice = saved.voice;
    if (typeof saved.rate === 'number' && saved.rate >= 0.6 && saved.rate <= 1.5) prefs.rate = saved.rate;
    // versão com voz: a resposta falada passa a vir ligada uma vez (depois vale o que a pessoa escolher)
    if (saved.voz2 !== true) prefs.speak = true;
    // Desde a 0.4.4, quem estava no padrão antigo ("sistema") passa para o automático, que usa Charon quando há chave.
    if (saved.voz3 !== true && prefs.voice === 'sistema') prefs.voice = 'auto';
    return prefs;
  } catch (_) {
    return { ...DEFAULT_PREFS };
  }
}
let prefs = loadPrefs();
function savePrefs(change) {
  prefs = { ...prefs, ...change };
  try { localStorage.setItem('jarvis.display', JSON.stringify(prefs)); } catch (_) { /* armazenamento indisponível */ }
  applyPrefs();
}
function applyPrefs() {
  root.dataset.theme = prefs.theme;
  $('company-tag').textContent = prefs.company.trim() ? prefs.company.trim().toUpperCase() : 'ESTAÇÃO LOCAL';
  document.body.classList.toggle('calm', prefs.calm);
  reactor && reactor.setCalm(prefs.calm);
  reactor && setTimeout(reactor.refreshColor, 60);
  if (speaker) {
    speaker.setEnabled(prefs.speak);
    speaker.setChoice(prefs.voice);
    speaker.setRate(prefs.rate);
    systemSpeaker.setVoiceName(prefs.voice.startsWith('sistema:') ? prefs.voice.slice(8) : '');
  }
  if (voice && voice.active()) setHeard('');
}

// ---------------- componentes visuais ----------------
const reactor = createReactor($('reactor'), $('reactor-energy'), hud);
const telemetry = createTelemetry(hud);
createRadar($('radar'), hud, telemetry);
const voice = createVoice($('wave'), hud);
let followArmed = false;
let holdMic = () => {};   // ligado ao reconhecimento de fala logo abaixo
const wake = createWake();
const conversation = createHistory(20);
function speakingChanged(on) {
  setSpeaking(on);
  // Enquanto fala, o reconhecimento pausa; quando termina, volta a ouvir e abre 20 s para a próxima
  // pergunta sem precisar dizer "Jarvis" de novo.
  holdMic(on);
  if (!on) {
    speaker && speaker.markEnded();
    if (followArmed) wake.follow();
  }
}
const systemSpeaker = createSpeaker(speakingChanged);
let vozReserva = false;
const speaker = createVoiceOut({
  system: systemSpeaker,
  onSpeaking: speakingChanged,
  hasGemini: () => !!(brainState && brainState.configurada),
  onFail: message => {
    setAlert('gvoice', 'bad', 'A voz do Gemini não saiu: ' + message + '. Falei com a voz do Windows até ela voltar.');
    log('Voz do Gemini: ' + message, 'bad');
  },
  onOk: () => (vozReserva ? setAlert('gvoice', 'info', 'O limite da voz do Gemini acabou por agora: falando com a voz reserva do Azure.') : setAlert('gvoice', null)),
  async fetchAudio(text, voz, fixa) {
    if (!hasToken() || !brainState.configurada) return null;
    const response = await api('/brain/falar', { method: 'POST', body: { texto: text.slice(0, 1200), voz, fixa: !!fixa }, label: 'Voz do JARVIS', kind: 'background' });
    vozReserva = response.headers.get('X-Jarvis-Voz') === 'azure';
    return response.blob();
  },
});
let brainState = { configurada: false, vozes_gemini: [], modulos_visiveis: null, memoria: null };
let pendingConfirm = null;
const listener = createListener({
  onText: text => { setHeard(''); heard(text); },
  onInterim: text => setHeard(text),
  isSpeaking: () => speaker.speaking(),
  onStatus: status => {
    if (status === 'negado') {
      setAlert('mic', 'warn', 'O reconhecimento de voz foi negado. Libere o microfone para o JARVIS no navegador.');
      respond('Não tenho permissão para ouvir, senhor. Libere o microfone para mim.', 'bad');
    } else if (status === 'sem-internet') {
      setAlert('mic', 'warn', 'O reconhecimento de voz precisa de internet. Verifique a conexão.');
    } else if (status === 'ouvindo') {
      setAlert('mic', 'ok', 'Reconhecimento de voz ativo em português.');
    }
    renderSubsystems();
  },
});
holdMic = on => listener.hold(on);
function idleMicText() {
  if (wake.attentive()) return 'PODE FALAR, SENHOR · ESTOU ATENTO';
  return prefs.wake ? 'MICROFONE LIGADO · DIGA "JARVIS" E O PEDIDO' : 'MICROFONE LIGADO · FALE COM O JARVIS';
}
function setHeard(text) {
  const el = $('mic-status');
  if (!el || !voice.active()) return;
  el.textContent = text ? 'OUVINDO: ' + text.toUpperCase().slice(0, 90) : idleMicText();
}
// Tudo o que o microfone entende passa por aqui: confirmação pendente, palavra "Jarvis" e então o comando.
function heard(text) {
  if (pendingConfirm) {
    const answer = confirmationAnswer(text);
    if (answer !== null) { line('you', text); pendingConfirm(answer); return; }
  }
  const result = wake.hear(text, prefs.wake);
  if (result.action === 'ignore') {
    const el = $('mic-status');
    if (el && voice.active()) el.textContent = 'OUVI: "' + text.slice(0, 60).toUpperCase() + '" · SEM "JARVIS", IGNOREI';
    return;
  }
  if (result.action === 'attend') {
    line('you', text);
    respond('Pois não, senhor?');
    setHeard('');
    return;
  }
  runCommand(result.text);
}
applyPrefs();
startParticles($('particles'));

let session = null;
let telemetryTimer = null;
let heartbeatTimer = null;
let linkOk = false;

// ---------------- estados ----------------
const STATE_NAMES = { standby: 'STANDBY', listening: 'LISTENING', thinking: 'THINKING', speaking: 'SPEAKING', executing: 'EXECUTING', alert: 'ALERT' };
onState((state, label) => {
  hud.dataset.state = state;
  $('core-state').textContent = STATE_NAMES[state];
  $('core-sub').textContent = hasToken() || state === 'alert' ? label : 'aguardando autorização';
  document.querySelectorAll('#state-steps li').forEach(li => li.classList.toggle('on', li.dataset.s === state));
  reactor.setState(state);
});

// ---------------- relógio ----------------
function tickClock() {
  const now = new Date();
  $('clock').textContent = now.toLocaleTimeString('pt-BR', { hour12: false });
  $('date').textContent = now.toLocaleDateString('pt-BR', { weekday: 'short', day: '2-digit', month: 'short', year: 'numeric' }).toUpperCase();
}
tickClock();
setInterval(tickClock, 1000);

// ---------------- atividade, alertas e tarefas ----------------
function time() { return new Date().toLocaleTimeString('pt-BR', { hour12: false }); }
function log(text, kind = 'info') {
  const list = $('activity');
  const li = document.createElement('li');
  li.className = kind;
  const t = document.createElement('time');
  t.textContent = time();
  const s = document.createElement('span');
  s.textContent = text;
  li.append(t, s);
  list.prepend(li);
  while (list.children.length > 40) list.lastChild.remove();
}

const alertState = new Map();
function setAlert(key, severity, text) {
  if (severity === null) alertState.delete(key);
  else alertState.set(key, { severity, text });
  const list = $('alerts');
  list.replaceChildren();
  const order = { bad: 0, warn: 1, info: 2, ok: 3 };
  const names = { bad: 'FALHA', warn: 'AVISO', info: 'INFO', ok: 'OK' };
  [...alertState.values()].sort((a, b) => order[a.severity] - order[b.severity]).slice(0, 5).forEach(item => {
    const li = document.createElement('li');
    li.dataset.sev = item.severity;
    const sev = document.createElement('span');
    sev.className = 'sev';
    sev.textContent = names[item.severity];
    const text = document.createElement('span');
    text.textContent = item.text;
    li.append(sev, text);
    list.append(li);
  });
}

let micTask = null;
let apiTasks = [];
function renderTasks() {
  const list = $('tasks');
  list.replaceChildren();
  const all = [...apiTasks];
  if (micTask) all.unshift(micTask);
  if (!all.length) {
    const li = document.createElement('li');
    li.className = 'muted';
    li.textContent = hasToken() ? 'Nenhuma tarefa em andamento.' : 'Aguardando autorização da sessão.';
    list.append(li);
    return;
  }
  const now = performance.now();
  for (const task of all.slice(0, 5)) {
    const li = document.createElement('li');
    const spin = document.createElement('span');
    spin.className = 'spin';
    const label = document.createElement('span');
    label.textContent = task.label;
    const t = document.createElement('span');
    t.className = 't';
    t.textContent = ((now - task.started) / 1000).toFixed(1) + ' s';
    li.append(spin, label, t);
    list.append(li);
  }
}
onTasks(list => { apiTasks = list; renderTasks(); });
setInterval(() => { if (apiTasks.length || micTask) renderTasks(); }, 250);

// ---------------- subsistemas ----------------
// Memória: fica guardada neste computador (protegida pelo Windows) e vale depois de fechar e abrir o JARVIS.
function memorySubsystem(authed) {
  const m = brainState.memoria;
  if (!authed) return { name: 'Memória', s: 'off', val: 'bloqueada', v: 0 };
  if (!m) return { name: 'Memória', s: 'warn', val: 'carregando', v: 10 };
  if (!m.ativa) return { name: 'Memória', s: 'warn', val: 'indisponível', v: 10, note: 'armazenamento protegido do Windows indisponível' };
  const n = m.fatos || 0;
  return { name: 'Memória', s: 'ok', val: n ? `ativa · ${n} ${n === 1 ? 'lembrança' : 'lembranças'}` : 'ativa · conversa salva',
    v: Math.min(100, 40 + n * 6), note: 'Diga, por exemplo: "Jarvis, lembre que meu time é o Sergipe".' };
}
function subsystems() {
  const authed = hasToken();
  return [
    { name: 'Visão e câmera', s: authed ? 'ok' : 'off', val: authed ? 'tela sob pedido' : 'bloqueado', v: authed ? 60 : 0, note: 'câmera: não disponível' },
    { name: 'Voz', s: voice.active() ? 'live' : 'warn', val: voice.active() ? (listener.active() ? 'ouvindo comandos' : 'microfone ativo') : 'microfone desligado', v: voice.active() ? Math.round(voice.level() * 100) : 25, note: listener.supported ? 'reconhecimento: português' : 'reconhecimento: indisponível neste navegador' },
    memorySubsystem(authed),
    { name: 'Arquivos', s: authed ? 'ok' : 'off', val: authed ? 'pasta do usuário' : 'bloqueado', v: authed ? 70 : 0 },
    { name: 'Controle do computador', s: authed ? 'ok' : 'off', val: authed ? 'trava ativa' : 'bloqueado', v: authed ? 100 : 0 },
    { name: 'Conectividade', s: linkOk ? 'ok' : 'warn', val: linkOk ? 'canal local' : 'sem resposta', v: linkOk ? 100 : 10 },
  ];
}
function renderSubsystems() {
  const list = $('subsystems');
  list.replaceChildren();
  for (const item of subsystems()) {
    const li = document.createElement('li');
    li.dataset.s = item.s;
    li.title = item.note || '';
    li.innerHTML = '<span class="dot"></span><span class="name"></span><span class="val"></span><span class="bar"><i></i></span>';
    li.querySelector('.name').textContent = item.name;
    li.querySelector('.val').textContent = item.val;
    li.querySelector('.bar i').style.setProperty('--v', item.v + '%');
    list.append(li);
  }
}
renderSubsystems();

// ---------------- transcrição do console ----------------
function line(who, text, cls) {
  const box = $('transcript');
  const p = document.createElement('p');
  if (cls) p.className = cls;
  const b = document.createElement('b');
  b.textContent = who === 'you' ? 'VOCÊ ›' : 'JARVIS ›';
  if (who === 'you') p.classList.add('you');
  p.append(b, document.createTextNode(text));
  box.append(p);
  while (box.children.length > 3) box.firstChild.remove();
}
// fixa: frase do próprio JARVIS, que se repete e pode ficar gravada (a resposta da conversa não é).
function respond(text, kind = 'ok', fixa = true) {
  line('jarvis', text, kind === 'bad' ? 'bad' : '');
  if (speaker.enabled()) { followArmed = true; speaker.say(text, false, fixa); } else wake.follow();
}

// ---------------- chamadas ao agente com estado visual ----------------
function failure(error, label) {
  const message = error instanceof ApiError ? error.message : 'Algo deu errado: ' + (error && error.message ? error.message : 'erro desconhecido');
  log(label + ': ' + message, 'bad');
  respond(message, 'bad');
  if (error && error.status === 423) {
    raiseAlert('trava de segurança acionada', 6000);
    setAlert('failsafe', 'bad', 'Trava do mouse acionada no canto da tela. Tire o mouse do canto para continuar.');
  } else if (!(error && (error.status === 401 || error.status === 503))) {
    raiseAlert('falha: ' + label.toLowerCase());
  }
  reactor.ripple && reactor.ripple();
}
async function call(path, { method = 'GET', body, label, kind = 'read' } = {}) {
  const end = begin(kind === 'action' ? 'action' : 'read');
  try {
    return await api(path, { method, body, label, kind });
  } catch (error) {
    failure(error, label);
    return null;
  } finally {
    end();
  }
}
async function read(path, body, label) {
  const response = await call(path, { method: 'POST', body, label, kind: 'read' });
  return response ? response.json() : null;
}
async function act(path, body, label) {
  const response = await call(path, { method: 'POST', body, label, kind: 'action' });
  if (!response) return false;
  log(label + '.', 'ok');
  reactor.ripple && reactor.ripple();
  return true;
}

// ---------------- confirmação ----------------
function confirmDialog(title, text, yesLabel) {
  const box = $('confirm');
  $('confirm-title').textContent = title;
  $('confirm-text').textContent = text;
  $('confirm-yes').textContent = yesLabel;
  box.hidden = false;
  $('confirm-no').focus();
  return new Promise(resolve => {
    const done = value => {
      if (box.hidden) return;
      pendingConfirm = null;
      box.hidden = true;
      $('confirm-yes').onclick = $('confirm-no').onclick = null;
      document.removeEventListener('keydown', onKey, true);
      resolve(value);
    };
    const onKey = e => { if (e.key === 'Escape') { e.stopPropagation(); done(false); } };
    document.addEventListener('keydown', onKey, true);
    $('confirm-yes').onclick = () => done(true);
    $('confirm-no').onclick = () => done(false);
    pendingConfirm = done;
  });
}

// ---------------- tela cheia ----------------
function enterFullscreen() {
  if (document.fullscreenElement || !document.documentElement.requestFullscreen) return;
  document.documentElement.requestFullscreen({ navigationUI: 'hide' }).catch(() => {});
}
function toggleFullscreen() {
  if (document.fullscreenElement) document.exitFullscreen().catch(() => {});
  else enterFullscreen();
}
$('btn-fullscreen').addEventListener('click', toggleFullscreen);
// Todo botão acende em verde por um instante ao ser tocado: confirma que o clique foi recebido.
document.addEventListener('click', e => {
  const b = e.target.closest && e.target.closest('.hbtn');
  if (!b || b.disabled) return;
  b.classList.add('tocado');
  setTimeout(() => b.classList.remove('tocado'), 450);
}, true);
$('btn-dev').addEventListener('click', () => modules.openDeveloper());

// ---------------- módulos ----------------
async function openUrl(url, label) {
  if (await act('/open-url', { url }, 'Abrir ' + (label || url))) respond('Abrindo ' + (label || url) + ' no navegador.');
}
const modules = createModules({
  session: () => session || {},
  call, read, act, log, respond, prefs: () => prefs, savePrefs,
  canSpeak: () => speaker.supported,
  toggleFullscreen,
  openUrl,
  openAddress(value) {
    const url = normalizeUrl(value);
    if (!url) { respond('Endereço inválido. Use um endereço da web como gov.br ou https://site.com.', 'bad'); return; }
    openUrl(url, new URL(url).hostname);
  },
  logout: message => logout(message),
  shutdown,
  api, apiJson,
  brain: () => brainState,
  reloadBrain: loadBrain,
  systemVoices: () => systemSpeaker.voices(),
  sampleVoice: () => speaker.say('Às suas ordens, senhor. Esta é a voz que vou usar.', true, true),
  confirm: confirmDialog,
});

async function shutdown() {
  const yes = await confirmDialog('DESLIGAR JARVIS', 'O agente será fechado neste computador. Para usar de novo, abra o Iniciar-JARVIS.', 'DESLIGAR');
  if (!yes) return;
  const ok = await act('/shutdown', undefined, 'Desligar o JARVIS');
  if (ok) {
    respond('JARVIS desligado. Até logo.');
    stopSession();
    clearToken();
    setAuthorized(false, 'Agente desligado. Abra o Iniciar-JARVIS para usar de novo.');
    linkOk = false;
    renderSubsystems();
  }
}

// ---------------- sessão ----------------
function setAuthorized(on, message) {
  hud.dataset.auth = on ? 'yes' : 'no';
  $('access').inert = on;
  if (!on) {
    modules.reset();
    $('token').value = '';
    if (message) { $('access-help').textContent = message; }
    setTimeout(() => $('token').focus(), 50);
  }
  setAlert('auth', on ? 'ok' : 'warn', on ? 'Sessão autorizada. A chave fica só na memória desta tela.' : 'Sessão não autorizada.');
  $('core-sub').textContent = on ? 'em espera' : 'aguardando autorização';
  renderSubsystems();
  renderTasks();
}
function stopSession() {
  clearInterval(telemetryTimer);
  telemetryTimer = null;
}
async function logout(message) {
  stopSession();
  await modules.leaveDeveloper();
  clearToken();
  session = null;
  conversation.clear();
  if (voice.active()) { listener.stop(); voice.stop(); }
  setAuthorized(false, 'Copie a chave mostrada na janela do Iniciar-JARVIS. Ela vale só para esta execução e não fica salva.');
  log(message || 'Sessão encerrada.', 'info');
  respond(message || 'Sessão encerrada.');
}
onAuthLost(detail => {
  stopSession();
  session = null;
  modules.forgetDeveloper();
  conversation.clear();
  setAuthorized(false, 'A chave não foi aceita ou expirou. Copie de novo a chave da janela do Iniciar-JARVIS.');
  log('Sessão recusada: ' + detail, 'bad');
});

$('access').addEventListener('submit', async event => {
  event.preventDefault();
  const value = $('token').value.trim();
  if (!value) { respond('Cole a chave de acesso para continuar.', 'bad'); $('token').focus(); return; }
  if (prefs.fullscreen) enterFullscreen();
  setToken(value);
  $('token').value = '';
  await startSession();
});

// Confere a chave (já colocada na memória por quem chamou) e liga o painel.
async function startSession({ automatic = false } = {}) {
  const end = begin('read');
  try {
    session = await apiJson('/session', { label: 'Autorizar a sessão', kind: 'read' });
  } catch (error) {
    session = null;
    clearToken();
    failure(error, 'Autorização');
    setAuthorized(false, error.status === 401 ? 'Chave incorreta. Copie de novo a chave da janela do Iniciar-JARVIS.' : (error.message || 'Não foi possível autorizar.'));
    return false;
  } finally {
    end();
  }
  $('version').textContent = 'v' + session.version;
  setAuthorized(true);
  log(automatic ? 'Sessão autorizada automaticamente pelo Iniciar-JARVIS.' : 'Sessão autorizada neste computador.', 'ok');
  await loadBrain();
  respond(chatReply('greet', new Date(), brainState.tratamento || 'senhor'));
  setTimeout(() => { if (!voice.active()) toggleMic(true); }, 400);
  reactor.ripple && reactor.ripple();
  pollTelemetry();
  telemetryTimer = setInterval(pollTelemetry, 2000);
  setInterval(pollAgenda, 4000);
  setInterval(pollPareamento, 3000);
  return true;
}

// ---------------- emparelhamento automático: celular/tablet do mesmo Wi-Fi pedindo para conectar ----------------
const pareamentoVistos = new Set();
let pareamentoAberto = false;
async function pollPareamento() {
  if (!hasToken() || pareamentoAberto || !$('confirm').hidden) return;
  let data;
  try { data = await apiJson('/ponte/pedidos', { kind: 'background' }); } catch { return; }
  const p = (data && data.pedidos || []).find(x => !pareamentoVistos.has(x.rid));
  if (!p) return;
  pareamentoVistos.add(p.rid);
  pareamentoAberto = true;
  try {
    const codigo = String(p.codigo).replace(/^(\d{3})(\d{3})$/, '$1 $2');
    respond('Senhor, o aparelho ' + p.nome + ' quer se conectar a este computador. Confira o código ' + codigo + '.');
    raiseAlert('pedido de conexão: ' + p.nome, 8000);
    const sim = await confirmDialog('CONECTAR APARELHO',
      p.nome + ' quer se conectar ao JARVIS deste computador. Só permita se o código mostrado no aparelho for ' + codigo + '.', 'PERMITIR');
    const r = await call('/ponte/pedidos/' + p.rid, { method: 'POST', body: { permitir: sim }, label: sim ? 'Permitir ' + p.nome : 'Recusar ' + p.nome, kind: 'action' });
    if (r && sim) { log(p.nome + ' conectado a este computador.', 'ok'); respond(p.nome + ' conectado, senhor.'); }
    else if (r) log('Pedido de ' + p.nome + ' recusado.', 'ok');
  } finally { pareamentoAberto = false; }
}

// ---------------- despertadores e lembretes: falar na hora e mostrar o PARAR ----------------
const agendaFalados = new Set();
let agendaBox = null;
async function pollAgenda() {
  if (!hasToken()) return;
  let data;
  try { data = await apiJson('/agenda', { kind: 'background' }); } catch { return; }
  if (!data) return;
  for (const d of data.disparos || []) {
    const chave = d.id + '@' + d.em;
    if (agendaFalados.has(chave)) continue;
    agendaFalados.add(chave);
    const fala = (d.tipo === 'despertador' ? 'Senhor, está na hora. ' : 'Senhor, lembrete: ') + d.texto;
    log((d.tipo === 'despertador' ? '⏰ ' : '🔔 ') + d.texto, 'ok');
    respond(fala, 'ok', false);
  }
  const tocando = data.tocando;
  if (tocando && !agendaBox) {
    agendaBox = document.createElement('div');
    agendaBox.setAttribute('role', 'alertdialog');
    agendaBox.style.cssText = 'position:fixed;inset:auto 0 12% 0;margin:auto;width:min(520px,90vw);z-index:9999;padding:22px;border-radius:18px;' +
      'background:rgba(6,18,34,.96);border:1px solid #29d3ff;box-shadow:0 0 40px #00c8ff88;color:#dff6ff;text-align:center;font:600 18px system-ui';
    const t = document.createElement('div');
    t.textContent = (tocando.tipo === 'despertador' ? '⏰ ' : '🔔 ') + tocando.texto;
    const b = document.createElement('button');
    b.type = 'button';
    b.className = 'hbtn hbtn-prime';
    b.style.cssText = 'margin-top:16px;font-size:18px;padding:12px 34px';
    b.textContent = 'PARAR';
    b.onclick = async () => { try { await api('/agenda/parar', { method: 'POST', kind: 'background' }); } catch {} agendaBox && agendaBox.remove(); agendaBox = null; };
    agendaBox.append(t, b);
    document.body.append(agendaBox);
  } else if (!tocando && agendaBox) { agendaBox.remove(); agendaBox = null; }
}

async function pollTelemetry() {
  if (!hasToken()) return;
  try {
    const data = await apiJson('/telemetry', { label: 'Telemetria', kind: 'background' });
    telemetry.update(data);
    reactor.setCpu(data.cpu.percent);
    $('uptime').textContent = formatDuration(data.uptime.system);
    if (data.memory.percent >= 90) setAlert('mem', 'warn', `Memória em ${Math.round(data.memory.percent)}%. Feche programas que não estiver usando.`);
    else setAlert('mem', null);
    if (data.cpu.percent >= 92) setAlert('cpu', 'warn', `Processador em ${Math.round(data.cpu.percent)}%.`);
    else setAlert('cpu', null);
    if (data.disk.percent !== null && data.disk.percent >= 92) setAlert('disk', 'warn', `Disco com ${Math.round(data.disk.percent)}% ocupado.`);
    else setAlert('disk', null);
    renderSubsystems();
  } catch (_) { /* a perda de sessão é tratada em onAuthLost; o elo é medido pelo heartbeat */ }
}

async function heartbeat() {
  try {
    const result = await ping();
    $('radar-latency').textContent = Math.max(1, Math.round(result.latency)) + ' ms';
    if (!linkOk) { setAlert('link', null); if (bootDone) log('Canal local com o agente ativo.', 'ok'); }
    linkOk = result.ok;
  } catch (_) {
    if (linkOk || !alertState.has('link')) {
      setAlert('link', 'bad', 'O agente não responde. Verifique a janela do Iniciar-JARVIS.');
      log('O agente local parou de responder.', 'bad');
      raiseAlert('agente sem resposta');
    }
    linkOk = false;
    $('radar-latency').textContent = '-- ms';
  }
  renderSubsystems();
}

// ---------------- microfone ----------------
voice.onChange(on => {
  $('btn-mic').setAttribute('aria-pressed', String(on));
  $('mic-status').classList.toggle('on', on);
  $('mic-status').textContent = on ? idleMicText() : 'MICROFONE DESLIGADO';
  setListening(on);
  micTask = on ? { label: 'Ouvindo comandos de voz', started: performance.now() } : null;
  renderTasks();
  renderSubsystems();
});
async function toggleMic(force) {
  const want = force === undefined ? !voice.active() : force;
  if (!want) { listener.stop(); voice.stop(); log('Microfone desligado.', 'info'); return; }
  try {
    await voice.start();
    if (listener.start()) {
      log('Microfone ligado: reconhecimento de voz em português ativo.', 'ok');
      respond(prefs.wake ? 'Estou ouvindo, senhor. É só dizer "Jarvis" e o pedido.' : 'Estou ouvindo, senhor.');
    } else {
      log('Este navegador não tem reconhecimento de voz.', 'bad');
      respond('Este navegador não tem reconhecimento de voz. Abra o JARVIS pelo ícone, que usa o Microsoft Edge.', 'bad');
    }
  } catch (error) {
    const denied = error && (error.name === 'NotAllowedError' || error.name === 'SecurityError');
    const message = denied ? 'O acesso ao microfone foi negado. Libere o microfone no navegador para ver a onda sonora.' : (error && error.message) || 'Não foi possível ligar o microfone.';
    respond(message, 'bad');
    log(message, 'bad');
    setAlert('mic', 'warn', message);
  }
}
$('btn-mic').addEventListener('click', () => toggleMic());
(function feedAudio() {
  if (voice.active()) {
    reactor.setAudio(voice.level(), voice.spectrum());
  } else {
    reactor.setAudio(0, null);
  }
  requestAnimationFrame(feedAudio);
})();

// ---------------- comandos ----------------
async function runCommand(raw) {
  const command = parseCommand(raw);
  if (command.type === 'empty') return;
  line('you', raw);
  if (command.type === 'unknown') { await think(raw); return; }
  const needsSession = !['help', 'fullscreen', 'mic', 'chat'].includes(command.type);
  if (needsSession && !hasToken()) { respond('Autorize a sessão primeiro com a chave do Iniciar-JARVIS.', 'bad'); $('token').focus(); return; }
  const end = begin('read');   // THINKING: interpretação local do comando
  await new Promise(r => setTimeout(r, 180));
  end();
  await execute(command);
}

// Executa um comando já interpretado (pelos comandos fixos ou pelo Gemini).
// quiet: a fala já foi dada pelo cérebro; aqui só avisa se algo falhar.
async function execute(command, { quiet = false } = {}) {
  const say = text => { if (!quiet) respond(text); };
  switch (command.type) {
    case 'help':
      respond('Comandos que eu entendo: ' + HELP_LINES.join(' · ') + '. Para o resto, é só conversar comigo.');
      break;
    case 'chat':
      respond(chatReply(command.kind, new Date(), brainState.tratamento || 'senhor'));
      break;
    case 'fullscreen': toggleFullscreen(); say('Alternando a tela cheia.'); break;
    case 'logout': logout('Sessão encerrada. A chave foi apagada desta tela.'); break;
    case 'shutdown': shutdown(); break;
    case 'mic': toggleMic(command.on); break;
    case 'capture':
      if (await modules.capture()) say('Tela capturada. Clique na imagem para agir no ponto escolhido.');
      break;
    case 'type':
      if (await act('/type', { text: command.text }, `Digitar ${command.text.length} caracteres`)) say('Texto digitado no programa em foco.');
      break;
    case 'url':
      if (await act('/open-url', { url: command.url }, 'Abrir ' + (command.label || command.url))) say('Abrindo ' + (command.label || command.url) + ' no navegador.');
      break;
    case 'scroll':
      if (await act('/scroll', { clicks: command.clicks }, command.clicks > 0 ? 'Rolar para cima' : 'Rolar para baixo')) say('Página rolada.');
      break;
    case 'hotkey':
      if (await act('/hotkey', { keys: command.keys }, 'Atalho ' + command.label)) say(command.label + ' executado.');
      break;
    case 'app':
      if (await act('/open-app', { app: command.app }, 'Abrir ' + command.label)) say('Abrindo ' + command.label + '.');
      break;
    case 'folder':
      modules.openFolder(command.path);
      say('Abrindo ' + command.label + '.');
      break;
    case 'module':
      modules.show(command.id);
      say('Módulo aberto.');
      break;
    default:
      respond('Não entendi esse comando. Digite "ajuda" para ver os comandos.', 'bad');
  }
}

function describeAction(command) {
  switch (command.type) {
    case 'type': return 'Digitar no programa em foco: "' + command.text.slice(0, 160) + (command.text.length > 160 ? '…"' : '"');
    case 'hotkey': return 'Apertar as teclas ' + command.label;
    case 'url': return 'Abrir ' + command.label;
    case 'app': return 'Abrir ' + command.label;
    case 'folder': return 'Abrir a pasta ' + command.label;
    case 'scroll': return command.clicks > 0 ? 'Rolar para cima' : 'Rolar para baixo';
    case 'capture': return 'Capturar a tela';
    default: return 'Executar a ação pedida';
  }
}

// O que não é comando fixo vai para o Gemini (com um histórico curto desta conversa).
async function think(text) {
  if (!hasToken()) { respond('Autorize a sessão primeiro com a chave do Iniciar-JARVIS.', 'bad'); $('token').focus(); return; }
  const end = begin('read');
  let data;
  try {
    data = await apiJson('/brain/conversar', { method: 'POST', body: { texto: text.slice(0, 1000), historico: conversation.list() }, label: 'Pensando', kind: 'read' });
  } catch (error) {
    failure(error, 'Cérebro');
    return;
  } finally {
    end();
  }
  if (data.origem === 'offline') {
    setAlert('ai', 'warn', data.resposta + (data.detalhe && data.motivo !== 'sem_chave' ? ' Motivo técnico: ' + data.detalhe : ''));
    respond(data.resposta + (data.motivo === 'sem_chave' || data.motivo === 'sem_internet' ? ' Diga "ajuda" para ouvir os comandos.' : ''), 'bad');
    return;
  }
  setAlert('ai', 'ok', 'Inteligência ativa (Gemini). Os comandos fixos continuam valendo.');
  if (data.agendado) log('Agenda: ' + data.agendado + '.', 'ok');
  if (data.lembrou || data.esqueceu) {
    if (data.lembrou) log('Memória: guardei "' + data.lembrou + '".', 'ok');
    if (data.esqueceu) log('Memória: esqueci ' + data.esqueceu + (data.esqueceu === 1 ? ' lembrança.' : ' lembranças.'), 'info');
    loadBrain().then(renderSubsystems);
  }
  conversation.add('usuario', text);
  conversation.add('jarvis', data.resposta);
  if (!data.acao) { respond(data.resposta, 'ok', data.origem === 'casa'); return; }
  if (data.confirmar) {
    respond(data.resposta + ' Posso fazer? Diga sim ou não.', 'ok', false);
    const yes = await confirmDialog('CONFIRMAR AÇÃO', describeAction(data.acao), 'CONFIRMAR');
    if (!yes) { respond('Cancelado, senhor.'); conversation.add('jarvis', 'Cancelado.'); return; }
    await execute(data.acao);
    return;
  }
  respond(data.resposta, 'ok', false);
  await execute(data.acao, { quiet: true });
}

async function loadBrain() {
  try {
    brainState = await apiJson('/brain/estado', { label: 'Inteligência', kind: 'background' });
  } catch (_) {
    return;
  }
  modules.setVisible(brainState.modulos_visiveis);
  if (brainState.empresa && !prefs.company) $('company-tag').textContent = brainState.empresa.toUpperCase();
  renderSubsystems();
  setAlert('ai', brainState.configurada ? 'ok' : 'info', brainState.configurada
    ? 'Inteligência ativa (Gemini). Fale "Jarvis" e o pedido; os comandos fixos continuam valendo.'
    : 'Inteligência (Gemini) ainda desligada: falta a chave. Clique em DESENVOLVEDOR RMD, no alto à direita. Os comandos fixos funcionam.');
  // A lista de vozes aberta em Ajustes se atualiza na hora (libera as vozes do Gemini depois da chave).
  document.dispatchEvent(new CustomEvent('jarvis:brain'));
}

$('cmd-form').addEventListener('submit', event => {
  event.preventDefault();
  const value = $('cmd').value;
  $('cmd').value = '';
  runCommand(value);
});

document.addEventListener('keydown', event => {
  if (event.key === 'Escape' && modules.isOpen() && $('confirm').hidden) { modules.close(); return; }
  const typing = /^(INPUT|TEXTAREA|SELECT)$/.test(document.activeElement && document.activeElement.tagName);
  if (event.key === '/' && !typing && hasToken()) { event.preventDefault(); $('cmd').focus(); }
});

// ---------------- partículas de fundo ----------------
function startParticles(canvas) {
  const ctx = canvas.getContext('2d');
  let dots = [];
  function resize() {
    const ratio = Math.min(2, window.devicePixelRatio || 1);
    canvas.width = Math.round(innerWidth * ratio);
    canvas.height = Math.round(innerHeight * ratio);
    dots = Array.from({ length: Math.round(innerWidth * innerHeight / 14000) }, () => ({
      x: Math.random() * canvas.width, y: Math.random() * canvas.height,
      z: .2 + Math.random() * .8, v: .05 + Math.random() * .25,
    }));
  }
  resize();
  addEventListener('resize', resize);
  function frame() {
    const rgb = getComputedStyle(hud).getPropertyValue('--sc').trim() || '0, 220, 255';
    ctx.clearRect(0, 0, canvas.width, canvas.height);
    for (const d of dots) {
      if (!prefs.calm) { d.y -= d.v * d.z; if (d.y < -4) { d.y = canvas.height + 4; d.x = Math.random() * canvas.width; } }
      ctx.fillStyle = `rgba(${rgb}, ${(d.z * .45).toFixed(2)})`;
      ctx.fillRect(d.x, d.y, d.z * 2.2, d.z * 2.2);
    }
    requestAnimationFrame(frame);
  }
  requestAnimationFrame(frame);
}

// ---------------- inicialização ----------------
let bootDone = false;
async function boot() {
  document.body.classList.add('booting');
  const logList = $('boot-log');
  const step = async (label, fn) => {
    const li = document.createElement('li');
    li.innerHTML = '<b>[ .. ]</b> ';
    li.append(document.createTextNode(label));
    logList.append(li);
    let ok = true, note = '';
    try { note = (await fn()) || ''; } catch (error) { ok = false; note = error.message || 'falhou'; }
    li.querySelector('b').textContent = ok ? '[ OK ]' : '[ ERRO ]';
    if (!ok) li.classList.add('bad');
    if (note) li.append(document.createTextNode(' · ' + note));
    await new Promise(r => setTimeout(r, prefs.calm ? 40 : 230));
    return ok;
  };
  await step('Núcleo visual', async () => { reactor.ignite(); return 'camadas acesas'; });
  const linked = await step('Canal local com o agente', async () => {
    const result = await ping();
    if (!result.ok) throw new Error('resposta inesperada');
    linkOk = true;
    $('version').textContent = 'v' + result.data.version;
    $('radar-latency').textContent = Math.max(1, Math.round(result.latency)) + ' ms';
    return '127.0.0.1 · ' + Math.max(1, Math.round(result.latency)) + ' ms';
  });
  await step('Trava de segurança do mouse', async () => 'ativa');
  await step('Microfone', async () => (navigator.mediaDevices ? 'disponível, desligado' : 'não disponível'));
  await step('Reconhecimento de voz', async () => (listener.supported ? 'português, pronto' : 'não disponível neste navegador'));
  let autoAuth = false;
  await step('Autorização', async () => {
    if (!bootTicket) return 'aguardando a chave';
    autoAuth = await redeemTicket(bootTicket);
    return autoAuth ? 'liberada pelo Iniciar-JARVIS' : 'bilhete vencido, use a chave';
  });
  document.body.classList.remove('booting');
  setTimeout(() => $('boot').classList.add('done'), 1600);
  bootDone = true;
  setAlert('ai', 'info', listener.supported ? 'Voz ativa: fale "Jarvis" e o pedido (ex.: "Jarvis, abrir calculadora").' : 'Este navegador não tem reconhecimento de voz; use o campo de comando.');
  setAlert('camera', 'info', 'Câmera não disponível nesta versão. A visão usa capturas da tela sob pedido.');
  setAuthorized(false);
  if (!linked) {
    linkOk = false;
    setAlert('link', 'bad', 'O agente não responde. Verifique a janela do Iniciar-JARVIS.');
    raiseAlert('agente sem resposta');
  }
  log('JARVIS iniciado. Aguardando autorização.', 'info');
  renderSubsystems();
  if (autoAuth) await startSession({ automatic: true });
  heartbeatTimer = setInterval(heartbeat, 4000);
  void heartbeatTimer;
  void currentState;
}
boot();
