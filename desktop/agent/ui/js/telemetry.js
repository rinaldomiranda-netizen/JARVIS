// Telemetria real do computador: CPU, memória, disco, rede e tempo ativo.
// Os valores vêm do agente local (/telemetry); nada aqui é simulado.

const NS = 'http://www.w3.org/2000/svg';

function color(hud) {
  return getComputedStyle(hud).getPropertyValue('--c').trim() || '0, 220, 255';
}

export function formatBytesPerSecond(value) {
  if (!Number.isFinite(value) || value < 0) return '--';
  const units = ['B/s', 'KB/s', 'MB/s', 'GB/s'];
  let index = 0;
  while (value >= 1024 && index < units.length - 1) { value /= 1024; index++; }
  return (value >= 100 || index === 0 ? Math.round(value) : value.toFixed(1)) + ' ' + units[index];
}

export function formatDuration(seconds) {
  if (!Number.isFinite(seconds)) return '--';
  const d = Math.floor(seconds / 86400);
  const h = Math.floor((seconds % 86400) / 3600);
  const m = Math.floor((seconds % 3600) / 60);
  return d > 0 ? `${d}d ${h}h` : `${String(h).padStart(2, '0')}h ${String(m).padStart(2, '0')}m`;
}

function buildGauge(box) {
  const svg = box.querySelector('svg');
  const make = (tag, attrs) => { const n = document.createElementNS(NS, tag); for (const k in attrs) n.setAttribute(k, attrs[k]); svg.appendChild(n); return n; };
  for (let i = 0; i < 40; i++) {
    const a = (-225 + i * 270 / 39) * Math.PI / 180;
    make('line', { x1: 60 + Math.cos(a) * 54, y1: 60 + Math.sin(a) * 54, x2: 60 + Math.cos(a) * (i % 5 ? 51 : 48), y2: 60 + Math.sin(a) * (i % 5 ? 51 : 48), stroke: 'currentColor', 'stroke-width': 1, opacity: .45 });
  }
  const length = 2 * Math.PI * 42 * .75;
  make('circle', { cx: 60, cy: 60, r: 42, fill: 'none', stroke: 'currentColor', 'stroke-width': 6, opacity: .12, 'stroke-dasharray': `${length} 999`, transform: 'rotate(135 60 60)' });
  const value = make('circle', { cx: 60, cy: 60, r: 42, fill: 'none', stroke: 'currentColor', 'stroke-width': 6, 'stroke-dasharray': `0 999`, transform: 'rotate(135 60 60)', 'stroke-linecap': 'butt' });
  value.style.transition = 'stroke-dasharray .9s ease';
  value.style.filter = 'drop-shadow(0 0 4px currentColor)';
  svg.style.color = 'rgb(var(--c))';
  return {
    set(percent) {
      const p = Math.max(0, Math.min(100, Number(percent) || 0));
      value.setAttribute('stroke-dasharray', `${(length * p / 100).toFixed(1)} 999`);
      box.querySelector('b').textContent = Number.isFinite(Number(percent)) ? Math.round(p) + '%' : '--';
      svg.style.color = p >= 90 ? 'rgb(255, 90, 110)' : p >= 75 ? 'rgb(255, 190, 80)' : 'rgb(var(--c))';
    },
  };
}

export function createTelemetry(hud) {
  const gauges = {
    cpu: buildGauge(document.getElementById('g-cpu')),
    mem: buildGauge(document.getElementById('g-mem')),
    disk: buildGauge(document.getElementById('g-disk')),
  };
  const coresCanvas = document.getElementById('cores');
  const spark = document.getElementById('netspark');
  const history = [];
  let previous = null;
  let latest = null;

  function drawCores(cores) {
    const ctx = coresCanvas.getContext('2d');
    const { width, height } = coresCanvas;
    ctx.clearRect(0, 0, width, height);
    const list = cores && cores.length ? cores : [];
    if (!list.length) return;
    const gap = 4, w = Math.max(2, (width - gap * (list.length - 1)) / list.length);
    const rgb = color(hud), segH = 3, segGap = 2, segments = Math.max(4, Math.floor(height / (segH + segGap)));
    list.forEach((value, i) => {
      const x = i * (w + gap), lit = Math.round(segments * value / 100);
      for (let s = 0; s < segments; s++) {
        const y = height - (s + 1) * (segH + segGap) + segGap;
        const hot = s >= segments * .85;
        ctx.fillStyle = s < lit
          ? (hot ? 'rgba(255, 176, 90, .85)' : `rgba(${rgb}, ${.35 + .55 * s / segments})`)
          : `rgba(${rgb}, .08)`;
        ctx.fillRect(x, y, w, segH);
      }
    });
  }

  function drawSpark() {
    const ctx = spark.getContext('2d');
    const { width, height } = spark;
    ctx.clearRect(0, 0, width, height);
    const rgb = color(hud);
    ctx.strokeStyle = `rgba(${rgb}, .15)`;
    for (let y = 0; y <= height; y += height / 4) { ctx.beginPath(); ctx.moveTo(0, y); ctx.lineTo(width, y); ctx.stroke(); }
    if (history.length < 2) return;
    const max = Math.max(1024, ...history.map(p => Math.max(p.down, p.up)));
    const plot = (key, stroke, fill) => {
      ctx.beginPath();
      history.forEach((p, i) => {
        const x = width * i / (60 - 1);
        const y = height - 2 - (height - 4) * Math.sqrt(p[key] / max);
        i ? ctx.lineTo(x, y) : ctx.moveTo(x, y);
      });
      ctx.strokeStyle = stroke; ctx.lineWidth = 1.5; ctx.stroke();
      if (fill) { ctx.lineTo(width * (history.length - 1) / 59, height); ctx.lineTo(0, height); ctx.fillStyle = fill; ctx.fill(); }
    };
    plot('down', `rgba(${rgb}, .95)`, `rgba(${rgb}, .12)`);
    plot('up', 'rgba(150, 170, 255, .85)');
  }

  return {
    update(data) {
      latest = data;
      gauges.cpu.set(data.cpu.percent);
      gauges.mem.set(data.memory.percent);
      gauges.disk.set(data.disk.percent);
      drawCores(data.cpu.cores);
      if (previous) {
        const seconds = Math.max(.5, data.time - previous.time);
        const down = Math.max(0, (data.network.received - previous.network.received) / seconds);
        const up = Math.max(0, (data.network.sent - previous.network.sent) / seconds);
        history.push({ down, up });
        if (history.length > 60) history.shift();
        document.getElementById('net-down').textContent = formatBytesPerSecond(down);
        document.getElementById('net-up').textContent = formatBytesPerSecond(up);
      }
      previous = data;
      document.getElementById('uptime').textContent = formatDuration(data.uptime.system);
      drawSpark();
    },
    lastRate() { return history.length ? history[history.length - 1] : null; },
    latest() { return latest; },
  };
}

/** Radar de atividade de rede: cada ponto é uma leitura real de tráfego. */
export function createRadar(canvas, hud, telemetry) {
  const ctx = canvas.getContext('2d');
  const blips = [];
  let sweep = 0;
  let last = performance.now();
  let lastSample = null;

  function frame(now) {
    const dt = Math.min(.05, (now - last) / 1000);
    last = now;
    sweep = (sweep + dt * 1.6) % (Math.PI * 2);
    const { width: w, height: h } = canvas;
    const cx = w / 2, cy = h / 2, R = Math.min(w, h) / 2 - 6;
    const rgb = color(hud);
    ctx.clearRect(0, 0, w, h);
    ctx.strokeStyle = `rgba(${rgb}, .28)`;
    ctx.lineWidth = 1;
    for (let i = 1; i <= 4; i++) { ctx.beginPath(); ctx.arc(cx, cy, R * i / 4, 0, Math.PI * 2); ctx.stroke(); }
    ctx.beginPath(); ctx.moveTo(cx - R, cy); ctx.lineTo(cx + R, cy); ctx.moveTo(cx, cy - R); ctx.lineTo(cx, cy + R); ctx.stroke();
    for (let i = 0; i < 72; i++) {
      const a = i * Math.PI / 36;
      const inner = i % 6 === 0 ? R - 10 : R - 5;
      ctx.beginPath(); ctx.moveTo(cx + Math.cos(a) * inner, cy + Math.sin(a) * inner); ctx.lineTo(cx + Math.cos(a) * R, cy + Math.sin(a) * R); ctx.stroke();
    }
    // feixe
    const grad = ctx.createConicGradient ? ctx.createConicGradient(sweep - .9, cx, cy) : null;
    if (grad) {
      grad.addColorStop(0, `rgba(${rgb}, 0)`);
      grad.addColorStop(.14, `rgba(${rgb}, .38)`);
      grad.addColorStop(.145, `rgba(${rgb}, 0)`);
      ctx.fillStyle = grad;
      ctx.beginPath(); ctx.moveTo(cx, cy); ctx.arc(cx, cy, R, 0, Math.PI * 2); ctx.fill();
    }
    ctx.strokeStyle = `rgba(${rgb}, .9)`;
    ctx.beginPath(); ctx.moveTo(cx, cy); ctx.lineTo(cx + Math.cos(sweep) * R, cy + Math.sin(sweep) * R); ctx.stroke();

    // novas leituras viram pontos na posição atual do feixe
    const sample = telemetry.lastRate();
    if (sample && sample !== lastSample) {
      lastSample = sample;
      const total = sample.down + sample.up;
      if (total > 0) {
        const dist = Math.min(.95, .15 + Math.log10(1 + total) / 8);
        blips.push({ a: sweep, d: dist, born: now, size: 2 + Math.min(5, Math.log10(1 + total)) });
      }
    }
    for (let i = blips.length - 1; i >= 0; i--) {
      const b = blips[i];
      const age = (now - b.born) / 9000;
      if (age >= 1) { blips.splice(i, 1); continue; }
      ctx.fillStyle = `rgba(${rgb}, ${(1 - age).toFixed(2)})`;
      ctx.beginPath(); ctx.arc(cx + Math.cos(b.a) * b.d * R, cy + Math.sin(b.a) * b.d * R, b.size, 0, Math.PI * 2); ctx.fill();
    }
    ctx.fillStyle = `rgba(${rgb}, 1)`;
    ctx.beginPath(); ctx.arc(cx, cy, 3, 0, Math.PI * 2); ctx.fill();
    requestAnimationFrame(frame);
  }
  requestAnimationFrame(frame);
}
