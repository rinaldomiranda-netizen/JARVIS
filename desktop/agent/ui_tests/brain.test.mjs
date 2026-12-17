// Testes da palavra "Jarvis", da confirmação por voz e do histórico (node --test).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createWake, confirmationAnswer, createHistory, GEMINI_VOICES } from '../ui/js/brain.js';

function clock() { let t = 1000; return { now: () => t, pass: ms => { t += ms; } }; }

test('"Jarvis" seguido do pedido executa só o pedido', () => {
  const w = createWake();
  assert.deepEqual(w.hear('Jarvis, abrir calculadora'), { action: 'run', text: 'abrir calculadora' });
  assert.deepEqual(w.hear('ok jarvis qual a capital da França'), { action: 'run', text: 'qual a capital da França' });
  assert.deepEqual(w.hear('Jarbas pesquisar clima'), { action: 'run', text: 'pesquisar clima' });
  assert.deepEqual(w.hear('abrir o word, Jarvis'), { action: 'run', text: 'abrir o word' });
});

test('frases sem "Jarvis" são ignoradas', () => {
  const w = createWake();
  assert.deepEqual(w.hear('vamos almoçar agora'), { action: 'ignore' });
  assert.deepEqual(w.hear(''), { action: 'ignore' });
});

test('"Jarvis" sozinho deixa atento por alguns segundos', () => {
  const c = clock();
  const w = createWake({ now: c.now });
  assert.deepEqual(w.hear('Jarvis'), { action: 'attend' });
  c.pass(3000);
  assert.deepEqual(w.hear('que horas são'), { action: 'run', text: 'que horas são' });
  assert.deepEqual(w.hear('e amanhã'), { action: 'ignore' });
  w.hear('Jarvis.');
  c.pass(13000);
  assert.deepEqual(w.hear('que horas são'), { action: 'ignore' });
});

test('depois de responder, aceita continuar a conversa sem repetir "Jarvis"', () => {
  const c = clock();
  const w = createWake({ now: c.now });
  w.follow();
  c.pass(2000);
  assert.equal(w.hear('e em Salvador?').action, 'run');
});

test('com a palavra de ativação desligada, tudo vira pedido', () => {
  assert.deepEqual(createWake().hear('abrir calculadora', false), { action: 'run', text: 'abrir calculadora' });
});

test('confirmação por voz', () => {
  for (const yes of ['sim', 'Sim, pode', 'pode fazer', 'confirmo', 'Jarvis, sim']) assert.equal(confirmationAnswer(yes), true, yes);
  for (const no of ['não', 'Não, cancela', 'cancelar', 'deixa pra lá']) assert.equal(confirmationAnswer(no), false, no);
  assert.equal(confirmationAnswer('qual o tempo hoje'), null);
});

test('histórico curto guarda só as últimas falas', () => {
  const h = createHistory(4);
  for (let i = 0; i < 7; i++) h.add(i % 2 ? 'jarvis' : 'usuario', 'fala ' + i);
  assert.equal(h.list().length, 4);
  assert.equal(h.list()[0].texto, 'fala 3');
  h.clear();
  assert.equal(h.list().length, 0);
});

test('vozes do Gemini oferecidas são masculinas e prontas (nenhuma clona pessoa real)', () => {
  assert.deepEqual(GEMINI_VOICES, ['Charon', 'Orus', 'Algenib', 'Iapetus', 'Alnilam', 'Rasalgethi', 'Schedar']);
  assert.ok(!GEMINI_VOICES.includes('Kore'));
});

test('"Java" também acorda o JARVIS (o reconhecimento às vezes escreve assim)', () => {
  const w = createWake();
  assert.deepEqual(w.hear('Java, qual a capital do Japão'), { action: 'run', text: 'qual a capital do Japão' });
});

test('depois da resposta, a conversa segue por 20 segundos sem repetir "Jarvis"', () => {
  const c = clock();
  const w = createWake({ now: c.now });
  w.follow();
  c.pass(18000);
  assert.deepEqual(w.hear('e quanto custa'), { action: 'run', text: 'e quanto custa' });
});
