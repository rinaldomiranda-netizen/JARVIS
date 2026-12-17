// Escolha da voz: Charon do Gemini por padrão quando há chave, e falha avisada (node --test).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { resolveVoice, createVoiceOut } from '../ui/js/brain.js';

function fakeSystem() {
  const said = [];
  return { said, supported: true, setRate() {}, setEnabled() {}, speaking: () => false, stop() {}, say(text) { said.push(text); } };
}

test('automático usa Charon com a chave e o Windows sem a chave', () => {
  assert.equal(resolveVoice('auto', true), 'gemini:Charon');
  assert.equal(resolveVoice('auto', false), 'sistema');
  assert.equal(resolveVoice(undefined, true), 'gemini:Charon');
  assert.equal(resolveVoice('gemini:Orus', true), 'gemini:Orus');
  assert.equal(resolveVoice('sistema', true), 'sistema');
});

test('com a chave salva depois, o automático passa a pedir a voz do Gemini', async () => {
  let key = false;
  const asked = [];
  const system = fakeSystem();
  const out = createVoiceOut({ system, onSpeaking() {}, hasGemini: () => key,
    fetchAudio: async (text, voz) => { asked.push(voz); throw new Error('sem áudio no teste'); } });
  out.setEnabled(true);
  await out.say('olá');
  assert.deepEqual(asked, []);
  key = true;
  await out.say('olá de novo');
  assert.deepEqual(asked, ['Charon']);
});

test('se a voz do Gemini falha, avisa o motivo antes de usar o Windows', async () => {
  const failures = [];
  const system = fakeSystem();
  const out = createVoiceOut({ system, onSpeaking() {}, hasGemini: () => true,
    onFail: message => failures.push(message),
    fetchAudio: async () => { throw new Error('HTTP 429: cota esgotada'); } });
  out.setEnabled(true);
  await out.say('teste');
  assert.deepEqual(failures, ['HTTP 429: cota esgotada']);
  assert.deepEqual(system.said, ['teste']);
});
