// Comunicação com o agente local (127.0.0.1).
// A chave da sessão fica somente na memória desta página: nunca é gravada no navegador.

let token = '';
let nextTaskId = 1;
const tasks = new Map();
const taskListeners = new Set();
const authListeners = new Set();

export class ApiError extends Error {
  constructor(message, status) {
    super(message);
    this.status = status;
  }
}

export function hasToken() { return token !== ''; }
export function setToken(value) { token = String(value || '').trim(); }
export function clearToken() { token = ''; }

export function onTasks(fn) { taskListeners.add(fn); fn([...tasks.values()]); }
export function onAuthLost(fn) { authListeners.add(fn); }
function emitTasks() { const list = [...tasks.values()]; taskListeners.forEach(fn => fn(list)); }

/**
 * Chama o agente.
 * kind: 'read' (consulta, estado THINKING), 'action' (ação no computador, estado EXECUTING)
 *       ou 'background' (telemetria; não aparece como tarefa).
 */
export async function api(path, { method = 'GET', body, label = path, kind = 'read', headers: extra } = {}) {
  const id = nextTaskId++;
  if (kind !== 'background') {
    tasks.set(id, { id, label, kind, started: performance.now() });
    emitTasks();
  }
  const headers = { ...(extra || {}), 'X-Jarvis-Token': token };
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  try {
    let response;
    try {
      response = await fetch(path, {
        method, headers, cache: 'no-store', credentials: 'omit',
        body: body === undefined ? undefined : JSON.stringify(body),
      });
    } catch (_) {
      throw new ApiError('O JARVIS não respondeu. Verifique se a janela do Iniciar-JARVIS continua aberta.', 0);
    }
    if (!response.ok) {
      let detail = 'Erro ' + response.status;
      try {
        const data = await response.json();
        if (data && typeof data.detail === 'string') detail = data.detail;
        else if (data && data.detail) detail = 'Dados inválidos para esta ação.';
        else if (data && typeof data.resposta === 'string') detail = data.resposta + (data.detalhe ? ' Motivo técnico: ' + data.detalhe : '');
      } catch (_) { /* resposta sem JSON */ }
      if (response.status === 401 || response.status === 503) {
        token = '';
        authListeners.forEach(fn => fn(detail));
      }
      throw new ApiError(detail, response.status);
    }
    return response;
  } finally {
    if (tasks.delete(id)) emitTasks();
  }
}

export async function apiJson(path, options) {
  const response = await api(path, options);
  return response.json();
}

/** Consulta pública de estado, usada para medir a conexão. */
export async function ping() {
  const started = performance.now();
  const response = await fetch('/status', { cache: 'no-store', credentials: 'omit' });
  const data = await response.json();
  return { ok: response.ok && data.name === 'JARVIS Desktop Control', latency: performance.now() - started, data };
}

/** Troca o bilhete de uso único (aberto pelo Iniciar-JARVIS) pela chave da sessão, sem mostrar a chave. */
export async function redeemTicket(ticket) {
  const response = await fetch('/session/redeem', {
    method: 'POST', cache: 'no-store', credentials: 'omit',
    headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ ticket }),
  });
  if (!response.ok) return false;
  const data = await response.json();
  setToken(data.token);
  return hasToken();
}
