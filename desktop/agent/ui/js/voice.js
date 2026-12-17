// Microfone e voz.
// O microfone desenha a forma de onda e o nível da sua voz. Nada é gravado em arquivo.
// Reconhecimento de fala (createListener): usa o reconhecimento em português do próprio Edge/Chrome
// (Web Speech API). No Edge o áudio da fala é processado pelo serviço de voz da Microsoft enquanto o
// microfone estiver ligado; quando o microfone é desligado, o reconhecimento para.
// Voz de resposta (createSpeaker): voz masculina natural em português instalada no Windows/Edge.

import { splitSpeech, estimateSpeechMs } from './brain.js';

export function createVoice(canvas, hud) {
  const ctx = canvas.getContext('2d');
  let stream = null, audio = null, analyser = null, timeData = null, freqData = null;
  let level = 0;
  const listeners = new Set();

  function resize() {
    const rect = canvas.getBoundingClientRect();
    const ratio = Math.min(2, window.devicePixelRatio || 1);
    canvas.width = Math.max(1, Math.round(rect.width * ratio));
    canvas.height = Math.max(1, Math.round(rect.height * ratio));
  }
  resize();
  window.addEventListener('resize', resize);

  async function start() {
    if (stream) return true;
    if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) throw new Error('Este navegador não oferece acesso ao microfone.');
    stream = await navigator.mediaDevices.getUserMedia({ audio: { echoCancellation: true, noiseSuppression: true }, video: false });
    audio = new (window.AudioContext || window.webkitAudioContext)();
    const source = audio.createMediaStreamSource(stream);
    analyser = audio.createAnalyser();
    analyser.fftSize = 1024;
    analyser.smoothingTimeConstant = .78;
    source.connect(analyser);
    timeData = new Uint8Array(analyser.fftSize);
    freqData = new Uint8Array(analyser.frequencyBinCount);
    listeners.forEach(fn => fn(true));
    return true;
  }

  function stop() {
    if (stream) stream.getTracks().forEach(track => track.stop());
    if (audio) audio.close().catch(() => {});
    stream = audio = analyser = null;
    level = 0;
    listeners.forEach(fn => fn(false));
  }

  function draw(now) {
    const { width: w, height: h } = canvas;
    const rgb = getComputedStyle(hud).getPropertyValue('--sc').trim() || '0, 220, 255';
    ctx.clearRect(0, 0, w, h);
    ctx.lineWidth = Math.max(1.2, h / 30);
    ctx.strokeStyle = `rgba(${rgb}, .95)`;
    ctx.shadowColor = `rgba(${rgb}, .9)`;
    ctx.shadowBlur = 8;
    ctx.beginPath();
    if (analyser) {
      analyser.getByteTimeDomainData(timeData);
      analyser.getByteFrequencyData(freqData);
      let sum = 0;
      for (let i = 0; i < timeData.length; i++) {
        const v = (timeData[i] - 128) / 128;
        sum += v * v;
        const x = w * i / (timeData.length - 1);
        const y = h / 2 + v * h * .9;
        i ? ctx.lineTo(x, y) : ctx.moveTo(x, y);
      }
      level = Math.min(1, Math.sqrt(sum / timeData.length) * 3.2);
    } else {
      // linha ociosa: indica que o canal está pronto, sem fingir captação
      const t = now / 1000;
      for (let x = 0; x <= w; x += 4) {
        const y = h / 2 + Math.sin(x / 26 + t * 2) * h * .03 * Math.sin(x / w * Math.PI);
        x ? ctx.lineTo(x, y) : ctx.moveTo(x, y);
      }
    }
    ctx.stroke();
    ctx.shadowBlur = 0;
    requestAnimationFrame(draw);
  }
  requestAnimationFrame(draw);

  return {
    start, stop,
    active: () => !!stream,
    level: () => level,
    spectrum: () => freqData,
    onChange(fn) { listeners.add(fn); },
  };
}

// Só português do Brasil. Ordem: vozes masculinas naturais (neurais) do Edge, depois masculinas do Windows,
// depois qualquer voz pt-BR. Voz de Portugal (pt-PT) só se o computador não tiver nenhuma pt-BR.
const MALE_BR = [/antonio/i, /donato/i, /fabio/i, /humberto/i, /julio/i, /nicolau/i, /valerio/i, /daniel/i];

export function pickJarvisVoice(voices) {
  const br = voices.filter(v => /^pt[-_]BR$/i.test(v.lang) || /brazil|brasil/i.test(v.name));
  const natural = v => /natural|online/i.test(v.name);
  for (const pattern of MALE_BR) {
    const found = br.find(v => pattern.test(v.name) && natural(v));
    if (found) return found;
  }
  for (const pattern of MALE_BR) {
    const found = br.find(v => pattern.test(v.name));
    if (found) return found;
  }
  return br.find(natural) || br[0] || voices.find(v => /^pt/i.test(v.lang)) || null;
}

export function brazilianVoices(voices) {
  return voices.filter(v => /^pt[-_]BR$/i.test(v.lang) || /brazil|brasil/i.test(v.name));
}

// Voz do Windows/Edge. A pessoa pode escolher uma voz pt-BR e a velocidade nos Ajustes;
// sem escolha, vale a voz masculina natural (ex.: Antonio). Nenhuma voz imita uma pessoa real.
export function createSpeaker(onSpeaking) {
  const supported = 'speechSynthesis' in window;
  let enabled = false;
  let voice = null;
  let wantedName = '';
  let rate = 1.0;
  let busy = false;      // falando agora (não confia só em speechSynthesis.speaking, que às vezes fica preso)
  let gen = 0;
  let guard = null;
  const waiters = new Set();
  function refresh() {
    if (!supported) return;
    const all = speechSynthesis.getVoices();
    voice = (wantedName && brazilianVoices(all).find(v => v.name === wantedName)) || pickJarvisVoice(all);
  }
  if (supported) {
    refresh();
    speechSynthesis.addEventListener('voiceschanged', refresh);
  }
  function finish(my) {
    if (my !== gen || !busy) return;
    busy = false;
    clearTimeout(guard);
    onSpeaking(false);
    waiters.forEach(fn => fn());
  }
  function stop() {
    gen++;
    if (supported) speechSynthesis.cancel();
    if (busy) { busy = false; clearTimeout(guard); onSpeaking(false); }
  }
  return {
    supported,
    setEnabled(value) { enabled = !!value && supported; if (!enabled && supported) stop(); },
    enabled: () => enabled,
    setVoiceName(name) { wantedName = String(name || ''); refresh(); },
    setRate(value) { rate = Math.min(1.5, Math.max(0.6, Number(value) || 1)); },
    voices: () => (supported ? brazilianVoices(speechSynthesis.getVoices()) : []),
    voiceName: () => (voice ? voice.name : ''),
    speaking: () => busy,
    stop,
    onIdle(fn) { waiters.add(fn); },
    say(text, force = false) {
      if ((!enabled && !force) || !text || !supported) return;
      stop();
      refresh();
      const my = gen;
      // Frases curtas, uma atrás da outra: o navegador corta falas longas no meio e às vezes
      // nem avisa que terminou. O vigia (guard) solta o microfone mesmo assim.
      const parts = splitSpeech(text);
      busy = true;
      let started = false;
      guard = setTimeout(() => finish(my), estimateSpeechMs(text, rate));
      parts.forEach((part, i) => {
        const utterance = new SpeechSynthesisUtterance(part);
        if (voice) utterance.voice = voice;
        utterance.lang = voice ? voice.lang : 'pt-BR';
        utterance.rate = rate;
        utterance.pitch = 0.82;   // mais grave e calmo, no estilo de um mordomo digital
        utterance.onstart = () => { if (my === gen && !started) { started = true; onSpeaking(true); } };
        if (i === parts.length - 1) utterance.onend = () => finish(my);
        utterance.onerror = () => finish(my);
        speechSynthesis.speak(utterance);
      });
    },
  };
}

// Reconhecimento de fala contínuo em português. Cada frase final vira um comando.
// Enquanto o JARVIS fala, o que o microfone escuta é ignorado (para ele não ouvir a própria voz).
export function createListener({ onText, onInterim, onStatus, isSpeaking }) {
  const Rec = window.SpeechRecognition || window.webkitSpeechRecognition;
  const supported = !!Rec;
  let rec = null, wanted = false, held = false, restartTimer = null, failures = 0;

  function build() {
    const r = new Rec();
    r.lang = 'pt-BR';
    r.continuous = true;
    r.interimResults = true;
    r.maxAlternatives = 1;
    r.onstart = () => { failures = 0; onStatus && onStatus('ouvindo'); };
    r.onresult = event => {
      if (held || r !== rec) return;
      let interim = '';
      for (let i = event.resultIndex; i < event.results.length; i++) {
        const res = event.results[i];
        const text = res[0].transcript.trim();
        if (res.isFinal) {
          if (text && !(isSpeaking && isSpeaking())) onText(text);
        } else interim += text + ' ';
      }
      if (onInterim) onInterim(isSpeaking && isSpeaking() ? '' : interim.trim());
    };
    r.onerror = event => {
      const err = event && event.error;
      if (err === 'not-allowed' || err === 'service-not-allowed') {
        wanted = false;
        onStatus && onStatus('negado');
      } else if (err === 'network') {
        failures++;
        onStatus && onStatus('sem-internet');
      } else if (err !== 'no-speech' && err !== 'aborted') {
        failures++;
        onStatus && onStatus('erro:' + err);
      }
    };
    r.onend = () => {
      if (rec === r) rec = null;
      if (wanted && !held) {
        clearTimeout(restartTimer);
        restartTimer = setTimeout(startRec, Math.min(8000, 250 + failures * 1500));
      } else if (!wanted) onStatus && onStatus('parado');
    };
    return r;
  }
  function startRec() {
    if (!wanted || held || rec) return;
    try { rec = build(); rec.start(); } catch (_) { rec = null; restartTimer = setTimeout(startRec, 1500); }
  }
  return {
    supported,
    start() { if (!supported) return false; wanted = true; startRec(); return true; },
    stop() { wanted = false; clearTimeout(restartTimer); if (rec) { try { rec.stop(); } catch (_) { /* já parado */ } } },
    active: () => wanted,
    // Enquanto o JARVIS fala, o reconhecimento fica pausado (ele não se ouve e não mistura a própria
    // voz com a próxima pergunta). Quando a fala acaba, volta a ouvir sozinho.
    hold(on) {
      on = !!on;
      if (on === held) return;
      held = on;
      clearTimeout(restartTimer);
      if (held) {
        const r = rec;
        rec = null;
        if (r) { try { r.abort(); } catch (_) { /* já parado */ } }
      } else if (wanted) {
        restartTimer = setTimeout(startRec, 350);
      }
    },
    held: () => held,
  };
}
