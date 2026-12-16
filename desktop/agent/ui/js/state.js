// Máquina de estados visuais do JARVIS.
// Cada estado vem de um fato real: microfone ligado, consulta em andamento,
// ação em execução, voz de resposta tocando ou erro.

export const STATES = ['standby', 'listening', 'thinking', 'speaking', 'executing', 'alert'];
const LABELS = {
  standby: 'em espera',
  listening: 'captando o microfone',
  thinking: 'processando o pedido',
  speaking: 'respondendo em voz alta',
  executing: 'executando no computador',
  alert: 'atenção',
};
const MIN_VISIBLE_MS = 1100;   // tempo mínimo para o estado ser percebido na tela

const flags = { listening: false, speaking: false, thinking: 0, executing: 0 };
let alertUntil = 0;
let alertText = '';
let holdUntil = { thinking: 0, executing: 0 };
let current = 'standby';
const listeners = new Set();
let timer = null;

export function onState(fn) { listeners.add(fn); fn(current, LABELS[current]); }
export function currentState() { return current; }

function compute() {
  const now = performance.now();
  let next = 'standby';
  if (flags.listening) next = 'listening';
  if (flags.speaking) next = 'speaking';
  if (flags.thinking > 0 || holdUntil.thinking > now) next = 'thinking';
  if (flags.executing > 0 || holdUntil.executing > now) next = 'executing';
  if (alertUntil > now) next = 'alert';
  const label = next === 'alert' && alertText ? alertText : LABELS[next];
  if (next !== current || next === 'alert') {
    current = next;
    listeners.forEach(fn => fn(current, label));
  }
  clearTimeout(timer);
  const pending = [alertUntil, holdUntil.thinking, holdUntil.executing].filter(t => t > now);
  if (pending.length) timer = setTimeout(compute, Math.min(...pending) - now + 10);
}

export function setListening(on) { flags.listening = !!on; compute(); }
export function setSpeaking(on) { flags.speaking = !!on; compute(); }

/** Marca o início de uma consulta (thinking) ou ação (executing); devolve a função de término. */
export function begin(kind) {
  const key = kind === 'action' ? 'executing' : 'thinking';
  flags[key] += 1;
  const started = performance.now();
  compute();
  let done = false;
  return () => {
    if (done) return;
    done = true;
    flags[key] = Math.max(0, flags[key] - 1);
    holdUntil[key] = Math.max(holdUntil[key], started + MIN_VISIBLE_MS);
    compute();
  };
}

export function raiseAlert(text, ms = 4200) {
  alertText = text || '';
  alertUntil = performance.now() + ms;
  compute();
}
