// Cérebro na interface: palavra "Jarvis", conversa curta com o Gemini e voz de resposta.
// Nada daqui guarda a chave da sessão nem a chave do Gemini.

// Como o reconhecimento costuma escrever "Jarvis" em português.
export const WAKE = /\b(jarvis|jarbas|javis|jarvi|jarves|djarvis|jarviz|jarvys|jarvas|java)\b[,.!?:]?/i;
const FILLER = /^(ok|okay|ei|hey|oi|olá|ola|e aí|e ai|alô|alo)[,.!\s]*/i;

/**
 * Palavra de ativação.
 * - "Jarvis, abrir calculadora" → executa "abrir calculadora".
 * - "Jarvis" sozinho → fica atento por alguns segundos e executa a próxima frase.
 * - Logo depois de uma resposta, dá para continuar a conversa sem repetir "Jarvis".
 * - Frases sem "Jarvis" fora dessas janelas são ignoradas.
 */
export function createWake({ attentiveMs = 12000, followMs = 20000, now = () => Date.now() } = {}) {
  let openUntil = 0;
  return {
    hear(text, enabled = true) {
      const raw = String(text || '').trim();
      if (!raw) return { action: 'ignore' };
      if (!enabled) return { action: 'run', text: raw };
      const match = raw.match(WAKE);
      if (match) {
        const after = raw.slice(match.index + match[0].length).replace(/^[\s,.!?:]+/, '').trim();
        const before = raw.slice(0, match.index).replace(FILLER, '').replace(/[\s,.!?:]+$/, '').trim();
        const command = after || before;
        if (!command) { openUntil = now() + attentiveMs; return { action: 'attend' }; }
        openUntil = 0;
        return { action: 'run', text: command };
      }
      if (now() < openUntil) { openUntil = 0; return { action: 'run', text: raw }; }
      return { action: 'ignore' };
    },
    follow() { openUntil = now() + followMs; },
    attentive: () => now() < openUntil,
    close() { openUntil = 0; },
  };
}

/** Resposta de voz para uma confirmação: true (sim), false (não) ou null (não entendi). */
export function confirmationAnswer(text) {
  const t = String(text || '').toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(WAKE, '').trim();
  if (/^(nao|negativo|cancela(r)?|cancelado|pare|para|deixa|esquece)\b/.test(t)) return false;
  if (/^(sim|pode|confirmo|confirmado|confirma(r)?|claro|isso|positivo|faca|faz|manda|ok)\b/.test(t)) return true;
  return null;
}

/** Histórico curto da conversa, só na memória desta tela. */
export function createHistory(max = 10) {
  let items = [];
  return {
    add(quem, texto) {
      if (!texto) return;
      items.push({ quem, texto: String(texto).slice(0, 600) });
      if (items.length > max) items = items.slice(-max);
    },
    list: () => items.slice(),
    clear() { items = []; },
  };
}

export const GEMINI_VOICES = ['Charon', 'Orus', 'Algenib', 'Iapetus', 'Alnilam', 'Rasalgethi', 'Schedar'];
export const GEMINI_VOICE_NOTES = {
  Charon: 'grave e informativa', Orus: 'firme', Algenib: 'rouca e grave', Iapetus: 'clara',
  Alnilam: 'firme e séria', Rasalgethi: 'calma, de locutor', Schedar: 'equilibrada',
};

/**
 * Saída de voz. "sistema" usa a voz do Windows/Edge; "gemini:<Voz>" usa a voz do Gemini
 * (quando a chave está configurada). Se falhar, avisa (onFail) e só então fala com a voz do Windows,
 * para nunca trocar de voz sem avisar.
 */
export const VOZ_PADRAO_GEMINI = 'Charon';

/** "auto" = voz Charon do Gemini quando há chave; sem chave, a voz do Windows. */
export function resolveVoice(choice, hasGemini) {
  const value = String(choice || 'auto');
  if (value === 'auto') return hasGemini ? 'gemini:' + VOZ_PADRAO_GEMINI : 'sistema';
  return value;
}

export function createVoiceOut({ system, fetchAudio, onSpeaking, onFail = () => {}, onOk = () => {}, hasGemini = () => false }) {
  let choice = 'auto';
  let rate = 1.0;
  let enabled = false;
  let audio = null;
  let lastEnd = 0;
  let seq = 0;
  function stopAudio() {
    if (audio) { audio.pause(); URL.revokeObjectURL(audio.src); audio = null; onSpeaking(false); lastEnd = Date.now(); }
  }
  return {
    setChoice(value) { choice = String(value || 'auto'); },
    choice: () => choice,
    effective: () => resolveVoice(choice, hasGemini()),
    setRate(value) { rate = Math.min(1.5, Math.max(0.6, Number(value) || 1)); system.setRate(rate); },
    setEnabled(value) { enabled = !!value; system.setEnabled(enabled); if (!enabled) stopAudio(); },
    enabled: () => enabled,
    supported: system.supported,
    // Também considera ocupado logo depois de falar, para o microfone não pegar o fim da própria voz.
    speaking: () => !!audio || system.speaking() || Date.now() - lastEnd < 700,
    markEnded() { lastEnd = Date.now(); },
    stop() { seq++; stopAudio(); system.stop(); },
    async say(text, force = false) {
      if ((!enabled && !force) || !text) return;
      const my = ++seq;
      stopAudio();
      system.stop();
      const current = resolveVoice(choice, hasGemini());
      if (current.startsWith('gemini:')) {
        let failure = null;
        const blob = await fetchAudio(text, current.slice(7)).catch(error => { failure = error; return null; });
        if (my !== seq) return;
        if (!blob) onFail(failure ? (failure.message || String(failure)) : 'a chave do Gemini não está configurada');
        else onOk();
        if (blob) {
          audio = new Audio(URL.createObjectURL(blob));
          audio.playbackRate = rate;
          audio.preservesPitch = true;
          audio.onplay = () => onSpeaking(true);
          audio.onended = audio.onerror = () => stopAudio();
          try { await audio.play(); return; } catch (_) { stopAudio(); }
        }
      }
      system.say(text, force);
    },
  };
}
