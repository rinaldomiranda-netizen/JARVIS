// Conversa contínua no computador: o microfone volta a ouvir depois de cada resposta (node --test).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { splitSpeech, estimateSpeechMs, createVoiceOut } from '../ui/js/brain.js';

globalThis.window = globalThis.window || globalThis;
const { createSpeaker, createListener } = await import('../ui/js/voice.js');

test('fala longa vira frases curtas, sem perder nada', () => {
  const text = 'Bom dia, senhor. ' + 'A previsão para Aracaju hoje é de sol forte com poucas nuvens e máxima de trinta e um graus. '.repeat(4) + 'Algo mais?';
  const parts = splitSpeech(text);
  assert.ok(parts.length > 1);
  assert.ok(parts.every(p => p.length <= 220));
  assert.equal(parts.join(' ').replace(/\s+/g, ' '), text.replace(/\s+/g, ' ').trim());
  assert.deepEqual(splitSpeech('Pois não, senhor?'), ['Pois não, senhor?']);
  assert.ok(estimateSpeechMs('x'.repeat(1200)) <= 180000 && estimateSpeechMs('oi') >= 4000);
});

function fakeSynth({ endFires = true } = {}) {
  const spoken = [];
  const synth = {
    speaking: false,
    getVoices: () => [],
    addEventListener() {},
    cancel() { synth.speaking = false; },
    speak(u) {
      spoken.push(u);
      synth.speaking = true;   // no navegador, às vezes fica "falando" para sempre
      setTimeout(() => { u.onstart && u.onstart(); if (endFires) setTimeout(() => u.onend && u.onend(), 5); }, 1);
    },
  };
  globalThis.speechSynthesis = synth;
  globalThis.SpeechSynthesisUtterance = function (text) { this.text = text; };
  return { synth, spoken };
}

test('a voz do Windows avisa o fim mesmo quando o navegador não avisa (vigia)', async () => {
  const { synth } = fakeSynth({ endFires: false });
  const events = [];
  const sp = createSpeaker(on => events.push(on));
  sp.setEnabled(true);
  const realTimeout = globalThis.setTimeout;
  let guardMs = 0;
  globalThis.setTimeout = (fn, ms) => { if (ms >= 4000) { guardMs = ms; return realTimeout(fn, 5); } return realTimeout(fn, ms); };
  try {
    sp.say('Que horas são? São dez horas.');
    await new Promise(r => realTimeout(r, 40));
  } finally { globalThis.setTimeout = realTimeout; }
  assert.ok(guardMs >= 4000);
  assert.equal(synth.speaking, true);          // o navegador continua dizendo que fala...
  assert.equal(sp.speaking(), false);           // ...mas o JARVIS já sabe que terminou
  assert.deepEqual(events, [true, false]);
});

test('a voz do Windows fala em partes e avisa o fim uma vez só', async () => {
  const { spoken } = fakeSynth();
  const events = [];
  const sp = createSpeaker(on => events.push(on));
  sp.setEnabled(true);
  sp.say('Primeira frase bem longa. '.repeat(20));
  await new Promise(r => setTimeout(r, 60));
  assert.ok(spoken.length > 1);
  assert.deepEqual(events, [true, false]);
  assert.equal(sp.speaking(), false);
});

function fakeRecognition() {
  const made = [];
  function Rec() { made.push(this); this.started = false; this.aborted = false; }
  Rec.prototype.start = function () { this.started = true; setTimeout(() => this.onstart && this.onstart(), 1); };
  Rec.prototype.stop = function () { setTimeout(() => this.onend && this.onend(), 1); };
  Rec.prototype.abort = function () { this.aborted = true; setTimeout(() => this.onend && this.onend(), 1); };
  globalThis.SpeechRecognition = Rec;
  return made;
}
const final = text => ({ resultIndex: 0, results: [Object.assign([{ transcript: text }], { isFinal: true })] });

test('enquanto o JARVIS fala, o microfone pausa e depois volta a ouvir sozinho', async () => {
  const made = fakeRecognition();
  const heard = [];
  const li = createListener({ onText: t => heard.push(t), isSpeaking: () => false });
  li.start();
  assert.equal(made.length, 1);
  made[0].onresult(final('Jarvis, que horas são'));
  li.hold(true);                                   // começou a falar a resposta
  assert.equal(made[0].aborted, true);
  made[0].onresult(final('são dez horas'));        // a própria voz não vira pergunta
  await new Promise(r => setTimeout(r, 30));
  assert.equal(made.length, 1);                    // não reinicia enquanto fala
  li.hold(false);                                  // terminou de falar
  await new Promise(r => setTimeout(r, 400));
  assert.equal(made.length, 2);
  assert.equal(made[1].started, true);
  made[1].onresult(final('e amanhã vai chover'));  // a segunda pergunta chega
  assert.deepEqual(heard, ['Jarvis, que horas são', 'e amanhã vai chover']);
  li.stop();
});

test('a voz do Gemini solta o microfone mesmo se o fim do áudio não for avisado', async () => {
  const realTimeout = globalThis.setTimeout;
  globalThis.URL.createObjectURL = () => 'blob:x';
  globalThis.URL.revokeObjectURL = () => {};
  globalThis.Audio = function () { this.pause = () => {}; this.play = async () => { this.onplay && this.onplay(); }; };
  const events = [];
  const out = createVoiceOut({ system: { supported: true, setRate() {}, setEnabled() {}, speaking: () => false, stop() {}, say() {} },
    onSpeaking: on => events.push(on), hasGemini: () => true, fetchAudio: async () => ({}) });
  out.setEnabled(true);
  globalThis.setTimeout = (fn, ms) => realTimeout(fn, ms >= 4000 ? 5 : ms);
  try {
    await out.say('Resposta do Gemini.');
    await new Promise(r => realTimeout(r, 40));
  } finally { globalThis.setTimeout = realTimeout; }
  assert.deepEqual(events, [true, false]);
});
