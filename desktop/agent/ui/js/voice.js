// Microfone e voz.
// O microfone é usado só para desenhar a forma de onda e o nível da sua voz;
// nada é gravado, enviado ou transcrito (a transcrição ainda não existe nesta versão).
// A voz de resposta usa a síntese de fala do próprio Windows e vem desligada.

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

export function createSpeaker(onSpeaking) {
  const supported = 'speechSynthesis' in window;
  let enabled = false;
  function pickVoice() {
    const voices = supported ? speechSynthesis.getVoices() : [];
    return voices.find(v => /pt-BR/i.test(v.lang)) || voices.find(v => /^pt/i.test(v.lang)) || null;
  }
  return {
    supported,
    setEnabled(value) { enabled = !!value && supported; if (!enabled && supported) speechSynthesis.cancel(); },
    enabled: () => enabled,
    say(text) {
      if (!enabled || !text) return;
      speechSynthesis.cancel();
      const utterance = new SpeechSynthesisUtterance(text);
      const voice = pickVoice();
      if (voice) utterance.voice = voice;
      utterance.lang = voice ? voice.lang : 'pt-BR';
      utterance.rate = 1.02;
      utterance.onstart = () => onSpeaking(true);
      utterance.onend = utterance.onerror = () => onSpeaking(false);
      speechSynthesis.speak(utterance);
    },
  };
}
