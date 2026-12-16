// Núcleo holográfico do JARVIS (desenho próprio, SVG + canvas).
// Reage ao estado atual, ao uso de CPU e ao nível real do microfone.

const NS = 'http://www.w3.org/2000/svg';
const C = 500;   // centro do viewBox 1000 × 1000

function el(tag, attrs, parent) {
  const node = document.createElementNS(NS, tag);
  for (const [key, value] of Object.entries(attrs || {})) node.setAttribute(key, value);
  if (parent) parent.appendChild(node);
  return node;
}
function polar(r, deg) {
  const a = (deg - 90) * Math.PI / 180;
  return [C + r * Math.cos(a), C + r * Math.sin(a)];
}
function arc(r, a0, a1) {
  const [x0, y0] = polar(r, a0);
  const [x1, y1] = polar(r, a1);
  return `M${x0.toFixed(2)} ${y0.toFixed(2)} A${r} ${r} 0 ${a1 - a0 > 180 ? 1 : 0} 1 ${x1.toFixed(2)} ${y1.toFixed(2)}`;
}
function sector(r0, r1, a0, a1) {
  const p = [polar(r1, a0), polar(r1, a1), polar(r0, a1), polar(r0, a0)].map(([x, y]) => [x.toFixed(2), y.toFixed(2)]);
  const large = a1 - a0 > 180 ? 1 : 0;
  return `M${p[0][0]} ${p[0][1]} A${r1} ${r1} 0 ${large} 1 ${p[1][0]} ${p[1][1]} L${p[2][0]} ${p[2][1]} A${r0} ${r0} 0 ${large} 0 ${p[3][0]} ${p[3][1]} Z`;
}
/** Brilho barato: traços largos e translúcidos por baixo (filtros SVG animados pesam na CPU). */
function glowStroke(node) {
  const width = Number(node.getAttribute('stroke-width')) || 2;
  for (const [factor, alpha] of [[5, .10], [2.6, .22]]) {
    const halo = node.cloneNode();
    halo.setAttribute('stroke-width', String(width * factor));
    halo.setAttribute('opacity', String(alpha));
    halo.setAttribute('stroke-linecap', 'round');
    node.parentNode.insertBefore(halo, node);
  }
  return node;
}
function polygon(points) { return points.map(([x, y]) => `${x.toFixed(2)},${y.toFixed(2)}`).join(' '); }

const PROFILE = {
  standby:   { spd: 1.0, scan: 1.0, glow: .75 },
  listening: { spd: 1.5, scan: 1.4, glow: .95 },
  thinking:  { spd: 3.2, scan: 5.5, glow: 1.0 },
  speaking:  { spd: 1.3, scan: 1.2, glow: 1.1 },
  executing: { spd: 4.2, scan: 3.0, glow: 1.15 },
  alert:     { spd: 0.45, scan: 0.6, glow: 1.2 },
};

export function createReactor(svg, canvas, hudElement) {
  svg.replaceChildren();
  const defs = el('defs', {}, svg);
  const grad = el('radialGradient', { id: 'rx-core' }, defs);
  el('stop', { offset: '0', 'stop-color': '#ffffff', 'stop-opacity': '1' }, grad);
  el('stop', { offset: '.32', 'stop-color': 'currentColor', 'stop-opacity': '.95' }, grad);
  el('stop', { offset: '.7', 'stop-color': 'currentColor', 'stop-opacity': '.22' }, grad);
  el('stop', { offset: '1', 'stop-color': 'currentColor', 'stop-opacity': '0' }, grad);
  const glow = el('filter', { id: 'rx-glow', x: '-50%', y: '-50%', width: '200%', height: '200%' }, defs);
  el('feGaussianBlur', { stdDeviation: '5', result: 'b' }, glow);
  const merge = el('feMerge', {}, glow);
  el('feMergeNode', { in: 'b' }, merge);
  el('feMergeNode', { in: 'SourceGraphic' }, merge);
  const textPath = el('path', { id: 'rx-text', d: `M ${C} ${C - 408} a 408 408 0 1 1 -0.01 0` }, defs);
  void textPath;

  // Cada camada: <g class=layer> (animação de entrada) > <g> (rotação).
  const layers = [];
  function layer(name) {
    const outer = el('g', { class: 'rx-layer rx-' + name, style: 'opacity:0;transform-origin:500px 500px;transform:scale(.7);transition:opacity .9s ease, transform 1.1s cubic-bezier(.2,.9,.2,1)' }, svg);
    const inner = el('g', {}, outer);
    layers.push(outer);
    return inner;
  }

  // 1. escala externa de marcações
  const ticks = layer('ticks');
  for (let i = 0; i < 180; i++) {
    const deg = i * 2;
    const major = i % 15 === 0;
    const [x0, y0] = polar(major ? 450 : 466, deg);
    const [x1, y1] = polar(major ? 490 : 480, deg);
    el('line', { x1: x0, y1: y0, x2: x1, y2: y1, stroke: 'currentColor', 'stroke-width': major ? 2.4 : 1, opacity: major ? .95 : .4 }, ticks);
  }
  el('circle', { cx: C, cy: C, r: 496, fill: 'none', stroke: 'currentColor', 'stroke-width': .8, opacity: .25 }, ticks);

  // 2. arcos de contenção
  const brackets = layer('brackets');
  el('circle', { cx: C, cy: C, r: 432, fill: 'none', stroke: 'currentColor', 'stroke-width': 1, opacity: .2 }, brackets);
  for (let i = 0; i < 4; i++) {
    const mid = 45 + i * 90;
    glowStroke(el('path', { d: arc(442, mid - 27, mid + 27), fill: 'none', stroke: 'currentColor', 'stroke-width': 6, opacity: .85 }, brackets));
    for (const end of [mid - 29, mid + 29]) {
      const [x0, y0] = polar(428, end);
      const [x1, y1] = polar(456, end);
      el('line', { x1: x0, y1: y0, x2: x1, y2: y1, stroke: 'currentColor', 'stroke-width': 2, opacity: .7 }, brackets);
    }
    el('path', { d: arc(452, mid + 32, mid + 58), fill: 'none', stroke: 'currentColor', 'stroke-width': 1.2, 'stroke-dasharray': '2 6', opacity: .6 }, brackets);
  }

  // 3. anel de texto técnico
  const ring = layer('text');
  const text = el('text', { fill: 'currentColor', opacity: .5, 'font-family': 'Share Tech Mono, monospace', 'font-size': 17, 'letter-spacing': 5 }, ring);
  const tp = el('textPath', { href: '#rx-text' }, text);
  tp.textContent = 'JARVIS · NÚCLEO DE ASSISTÊNCIA LOCAL · CANAL 127.0.0.1 · TRAVA DE SEGURANÇA ATIVA · JARVIS · NÚCLEO DE ASSISTÊNCIA LOCAL · CANAL 127.0.0.1 · ';

  // 4. anel segmentado de energia (CPU, microfone ou varredura)
  const segLayer = layer('segments');
  const segments = [];
  for (let i = 0; i < 72; i++) {
    const a0 = i * 5 + .7;
    segments.push(el('path', { d: sector(364, 392, a0, a0 + 3.6), fill: 'currentColor', opacity: .12 }, segLayer));
  }

  // 5. varredor
  const scanner = layer('scanner');
  el('circle', { cx: C, cy: C, r: 342, fill: 'none', stroke: 'currentColor', 'stroke-width': 1, opacity: .25 }, scanner);
  glowStroke(el('path', { d: arc(342, 0, 62), fill: 'none', stroke: 'currentColor', 'stroke-width': 4, opacity: .95 }, scanner));
  el('path', { d: arc(342, 180, 212), fill: 'none', stroke: 'currentColor', 'stroke-width': 2.5, opacity: .6 }, scanner);
  const execArc = el('path', { d: arc(352, 0, 1), fill: 'none', stroke: 'currentColor', 'stroke-width': 3, opacity: 0, 'stroke-linecap': 'round' }, scanner.parentNode);

  // 6. barras radiais (nível real do microfone)
  const barLayer = layer('bars');
  const bars = [];
  for (let i = 0; i < 96; i++) {
    const deg = i * 3.75;
    const [x0, y0] = polar(290, deg);
    bars.push({ node: el('line', { x1: x0, y1: y0, x2: x0, y2: y0, stroke: 'currentColor', 'stroke-width': 2.2, opacity: .7, 'stroke-linecap': 'round' }, barLayer), deg });
  }

  // 7. carcaça hexagonal com lâminas
  const housing = layer('housing');
  el('polygon', { points: polygon([0, 60, 120, 180, 240, 300].map(d => polar(262, d))), fill: 'none', stroke: 'currentColor', 'stroke-width': 2, opacity: .8 }, housing);
  el('polygon', { points: polygon([30, 90, 150, 210, 270, 330].map(d => polar(244, d))), fill: 'none', stroke: 'currentColor', 'stroke-width': 1, opacity: .4 }, housing);
  for (let i = 0; i < 6; i++) {
    const d = i * 60;
    el('polygon', {
      points: polygon([polar(132, d - 11), polar(222, d - 17), polar(222, d + 17), polar(132, d + 11)]),
      fill: 'currentColor', 'fill-opacity': .1, stroke: 'currentColor', 'stroke-width': 1.6, opacity: .85,
    }, housing);
    const [ax, ay] = polar(146, d);
    const [bx, by] = polar(208, d);
    el('line', { x1: ax, y1: ay, x2: bx, y2: by, stroke: 'currentColor', 'stroke-width': 1, opacity: .7 }, housing);
    const [nx, ny] = polar(236, d + 30);
    el('circle', { cx: nx, cy: ny, r: 5, fill: 'currentColor', opacity: .9 }, housing);
  }

  // 8. anéis internos
  const innerDash = layer('inner');
  glowStroke(el('circle', { cx: C, cy: C, r: 118, fill: 'none', stroke: 'currentColor', 'stroke-width': 3, opacity: .9 }, innerDash));
  el('circle', { cx: C, cy: C, r: 104, fill: 'none', stroke: 'currentColor', 'stroke-width': 2, 'stroke-dasharray': '3 9', opacity: .65 }, innerDash);

  // 9. núcleo luminoso
  const coreLayer = layer('core');
  const halo = el('circle', { cx: C, cy: C, r: 170, fill: 'url(#rx-core)', opacity: .32 }, coreLayer);
  el('circle', { cx: C, cy: C, r: 92, fill: 'url(#rx-core)', opacity: .95 }, coreLayer);
  const heart = el('circle', { cx: C, cy: C, r: 30, fill: '#ffffff', opacity: .95 }, coreLayer);

  // 10. ondas de resposta
  const rippleLayer = el('g', {}, svg);

  // ---------- partículas de energia ----------
  const ctx = canvas.getContext('2d');
  const particles = Array.from({ length: 120 }, () => spawnParticle(true));
  function spawnParticle(anywhere) {
    return { a: Math.random() * Math.PI * 2, r: anywhere ? .2 + Math.random() * .3 : .48 + Math.random() * .06, v: .02 + Math.random() * .05, s: .6 + Math.random() * 1.6 };
  }
  function resize() {
    const rect = canvas.getBoundingClientRect();
    const ratio = Math.min(2, window.devicePixelRatio || 1);
    canvas.width = Math.max(1, Math.round(rect.width * ratio));
    canvas.height = Math.max(1, Math.round(rect.height * ratio));
  }
  resize();
  window.addEventListener('resize', resize);

  // ---------- laço de animação ----------
  const angles = { ticks: 0, brackets: 0, text: 0, scanner: 0, housing: 0, inner: 0, exec: 0 };
  const groups = { ticks, brackets, text: ring, scanner, housing, inner: innerDash };
  let state = 'standby';
  let speed = 1, scan = 1, glowLevel = .75;
  let cpu = 0, level = 0, spectrum = null, calm = false;
  let rgb = '0, 220, 255';
  let last = performance.now();
  let nextRipple = 0;

  function readColor() {
    const value = getComputedStyle(hudElement).getPropertyValue('--sc').trim();
    if (value) rgb = value;
  }

  function ripple(strength = 1) {
    const circle = el('circle', { cx: C, cy: C, r: 120, fill: 'none', stroke: 'currentColor', 'stroke-width': 3 * strength, opacity: .8 }, rippleLayer);
    const born = performance.now();
    circle._born = born;
  }

  function frame(now) {
    const dt = Math.min(.05, (now - last) / 1000);
    last = now;
    const target = PROFILE[state] || PROFILE.standby;
    const k = Math.min(1, dt * 2.5);
    const factor = calm ? .35 : 1;
    speed += (target.spd * factor - speed) * k;
    scan += (target.scan * factor - scan) * k;
    glowLevel += (target.glow - glowLevel) * k;

    angles.ticks += 2.2 * speed * dt;
    angles.brackets -= 5 * speed * dt;
    angles.text += 3 * speed * dt;
    angles.scanner += 34 * scan * dt;
    angles.housing -= 4.5 * speed * dt;
    angles.inner += 22 * speed * dt;
    for (const [name, group] of Object.entries(groups)) group.setAttribute('transform', `rotate(${angles[name].toFixed(3)} ${C} ${C})`);

    // anel segmentado
    const t = now / 1000;
    const lit = state === 'listening' ? Math.min(1, .08 + level * 1.6) : Math.max(.06, cpu / 100);
    for (let i = 0; i < segments.length; i++) {
      const f = i / segments.length;
      let o;
      if (state === 'thinking') o = .14 + .8 * Math.max(0, Math.cos((f * 6 - t * 2.2) * Math.PI)) ** 6;
      else if (state === 'executing') o = ((f + 1 - (t * .9) % 1) % 1) < .18 ? .95 : .14;
      else if (state === 'alert') o = (Math.floor(t * 3) % 2 === 0 && i % 2 === 0) ? .95 : .2;
      else o = f < lit ? .9 : .12;
      segments[i].setAttribute('opacity', o.toFixed(2));
    }

    // barras radiais
    for (let i = 0; i < bars.length; i++) {
      let amp;
      if (state === 'listening' && spectrum) amp = spectrum[Math.floor((i < 48 ? i : 95 - i) * spectrum.length / 52)] / 255;
      else if (state === 'speaking') amp = .25 + .35 * Math.abs(Math.sin(t * 6 + i * .45)) * Math.abs(Math.sin(t * 2.3 + i * .13));
      else if (state === 'thinking') amp = .08 + .25 * Math.max(0, Math.sin(t * 5 - i * .26));
      else amp = .04 + .04 * Math.sin(t * 1.4 + i * .5);
      const len = 6 + amp * 44;
      const [x1, y1] = polar(290 + len, bars[i].deg);
      bars[i].node.setAttribute('x2', x1.toFixed(1));
      bars[i].node.setAttribute('y2', y1.toFixed(1));
    }

    // núcleo pulsante
    const pulse = 1 + .05 * Math.sin(t * (state === 'thinking' ? 6 : 2)) + level * .4;
    halo.setAttribute('r', (170 * pulse * glowLevel).toFixed(1));
    halo.setAttribute('opacity', (.22 + .18 * glowLevel).toFixed(2));
    heart.setAttribute('r', (28 + 4 * Math.sin(t * 3) + level * 18).toFixed(1));

    // arco de execução
    if (state === 'executing') {
      angles.exec = (angles.exec + 260 * dt) % 360;
      execArc.setAttribute('d', arc(352, angles.exec, angles.exec + 110));
      execArc.setAttribute('opacity', '.95');
    } else execArc.setAttribute('opacity', '0');

    // ondas
    if ((state === 'speaking' || state === 'alert') && now > nextRipple) {
      ripple(state === 'alert' ? 1.4 : 1);
      nextRipple = now + (state === 'alert' ? 900 : 650);
    }
    for (const node of [...rippleLayer.children]) {
      const age = (now - node._born) / 1600;
      if (age >= 1) { node.remove(); continue; }
      node.setAttribute('r', (120 + age * 370).toFixed(1));
      node.setAttribute('opacity', (.8 * (1 - age)).toFixed(2));
    }

    // partículas
    const w = canvas.width, h = canvas.height, size = Math.min(w, h);
    ctx.clearRect(0, 0, w, h);
    ctx.globalCompositeOperation = 'lighter';
    for (const p of particles) {
      p.r -= p.v * dt * (state === 'executing' || state === 'thinking' ? 2.4 : 1) * factor;
      p.a += dt * (.25 + speed * .12) * factor;
      if (p.r < .09) Object.assign(p, spawnParticle(false));
      const x = w / 2 + Math.cos(p.a) * p.r * size;
      const y = h / 2 + Math.sin(p.a) * p.r * size;
      const alpha = Math.min(1, (p.r - .09) * 6) * .55;
      ctx.fillStyle = `rgba(${rgb}, ${alpha.toFixed(3)})`;
      ctx.beginPath();
      ctx.arc(x, y, p.s * (size / 900), 0, Math.PI * 2);
      ctx.fill();
    }
    ctx.globalCompositeOperation = 'source-over';
    requestAnimationFrame(frame);
  }
  requestAnimationFrame(frame);

  return {
    setState(next) { state = next; requestAnimationFrame(readColor); setTimeout(readColor, 800); },
    setCpu(value) { cpu = Number(value) || 0; },
    setAudio(nextLevel, nextSpectrum) { level = nextLevel || 0; spectrum = nextSpectrum || null; },
    setCalm(value) { calm = !!value; },
    refreshColor: readColor,
    ripple,
    /** Acende as camadas uma a uma (animação de inicialização). */
    ignite() {
      return new Promise(resolve => {
        layers.slice().reverse().forEach((node, index) => {
          setTimeout(() => { node.style.opacity = '1'; node.style.transform = 'scale(1)'; }, 120 + index * 170);
        });
        setTimeout(() => { ripple(1.6); readColor(); resolve(); }, 120 + layers.length * 170 + 400);
      });
    },
  };
}
