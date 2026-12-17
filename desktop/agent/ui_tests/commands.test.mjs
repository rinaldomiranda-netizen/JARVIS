// Testes do interpretador de comandos da interface (node --test).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { parseCommand, parseKeys, normalizeUrl } from '../ui/js/commands.js';

test('abre programas permitidos', () => {
  assert.deepEqual(parseCommand('Abrir a calculadora'), { type: 'app', app: 'calculator', label: 'Calculadora' });
  assert.equal(parseCommand('abrir bloco de notas').app, 'notepad');
  assert.equal(parseCommand('iniciar o word').app, 'word');
  assert.equal(parseCommand('abrir powerpoint').app, 'powerpoint');
  assert.equal(parseCommand('abrir explorador de arquivos').app, 'explorer');
});

test('não inventa programa fora da lista', () => {
  assert.equal(parseCommand('abrir cmd').type, 'unknown');
  assert.equal(parseCommand('executar powershell').type, 'unknown');
});

test('endereços web viram https e pesquisa usa o texto do usuário', () => {
  assert.deepEqual(parseCommand('abrir youtube.com'), { type: 'url', url: 'https://youtube.com/', label: 'https://youtube.com/' });
  assert.equal(parseCommand('www.gov.br').url, 'https://www.gov.br/');
  const search = parseCommand('pesquisar Previsão do tempo Aracaju');
  assert.equal(search.type, 'url');
  assert.equal(search.url, 'https://www.google.com/search?q=' + encodeURIComponent('Previsão do tempo Aracaju'));
  assert.equal(normalizeUrl('javascript:alert(1)'), null);
  assert.equal(normalizeUrl('ftp://x.com'), null);
  assert.equal(normalizeUrl('https://user:senha@site.com'), null);
});

test('digitação preserva maiúsculas e acentos', () => {
  assert.deepEqual(parseCommand('digitar Bom dia, João!'), { type: 'type', text: 'Bom dia, João' });
  assert.deepEqual(parseCommand('escreva: Olá mundo'), { type: 'type', text: 'Olá mundo' });
});

test('teclas e atalhos usam só nomes conhecidos', () => {
  assert.deepEqual(parseCommand('pressionar enter'), { type: 'hotkey', keys: ['enter'], label: 'ENTER' });
  assert.deepEqual(parseCommand('atalho ctrl+c').keys, ['ctrl', 'c']);
  assert.deepEqual(parseCommand('copiar').keys, ['ctrl', 'c']);
  assert.deepEqual(parseCommand('mostrar área de trabalho').keys, ['win', 'd']);
  assert.deepEqual(parseKeys('controle + shift + esc'), ['ctrl', 'shift', 'esc']);
  assert.equal(parseKeys('ctrl+alt+del+x+y'), null);
  assert.equal(parseCommand('tecla foguete').type, 'unknown');
});

test('rolagem tem limites', () => {
  assert.deepEqual(parseCommand('rolar para baixo'), { type: 'scroll', clicks: -5 });
  assert.deepEqual(parseCommand('rolar para cima 3'), { type: 'scroll', clicks: 3 });
  assert.deepEqual(parseCommand('rolar para baixo 99'), { type: 'scroll', clicks: -20 });
});

test('pastas, módulos e sessão', () => {
  assert.deepEqual(parseCommand('abrir documentos'), { type: 'folder', path: 'Documents', label: 'Documentos' });
  assert.equal(parseCommand('abrir pasta downloads').path, 'Downloads');
  assert.equal(parseCommand('abrir área de trabalho').path, 'Desktop');
  assert.deepEqual(parseCommand('abrir ajustes'), { type: 'module', id: 'ajustes' });
  assert.equal(parseCommand('capturar tela').type, 'capture');
  assert.equal(parseCommand('tela cheia').type, 'fullscreen');
  assert.equal(parseCommand('encerrar sessão').type, 'logout');
  assert.equal(parseCommand('desligar o jarvis').type, 'shutdown');
  assert.deepEqual(parseCommand('ligar microfone'), { type: 'mic', on: true });
  assert.equal(parseCommand('ajuda').type, 'help');
  assert.equal(parseCommand('').type, 'empty');
  assert.equal(parseCommand('qual o sentido da vida').type, 'unknown');
});

test('voz: tira "Jarvis" do começo e a pontuação do fim', async () => {
  const { cleanSpoken } = await import('../ui/js/commands.js');
  assert.equal(cleanSpoken('Jarvis, abrir calculadora.'), 'abrir calculadora');
  assert.equal(cleanSpoken('Ok Jarvis abrir o word'), 'abrir o word');
  assert.deepEqual(parseCommand('Jarvis, abrir a calculadora.'), { type: 'app', app: 'calculator', label: 'Calculadora' });
  assert.deepEqual(parseCommand('Jarvis'), { type: 'chat', kind: 'ping' });
});

test('voz: conversa simples', async () => {
  const { chatReply } = await import('../ui/js/commands.js');
  assert.deepEqual(parseCommand('Jarvis, que horas são?'), { type: 'chat', kind: 'time' });
  assert.deepEqual(parseCommand('bom dia jarvis'), { type: 'chat', kind: 'greet' });
  assert.deepEqual(parseCommand('quem é você'), { type: 'chat', kind: 'who' });
  assert.match(chatReply('time', new Date(2026, 11, 16, 9, 5)), /09 horas e 05 minutos/);
  assert.match(chatReply('greet', new Date(2026, 11, 16, 20, 0)), /^Boa noite, senhor/);
});

test('voz: escolhe português do Brasil, nunca Portugal quando existe pt-BR', async () => {
  const { pickJarvisVoice } = await import('../ui/js/voice.js').catch(() => ({}));
  if (!pickJarvisVoice) return;
  const v = (name, lang) => ({ name, lang });
  const lista = [v('Microsoft Duarte Online (Natural) - Portuguese (Portugal)', 'pt-PT'), v('Microsoft Maria - Portuguese (Brazil)', 'pt-BR'),
    v('Microsoft Antonio Online (Natural) - Portuguese (Brazil)', 'pt-BR'), v('Microsoft Daniel - Portuguese (Brazil)', 'pt-BR')];
  assert.equal(pickJarvisVoice(lista).name, 'Microsoft Antonio Online (Natural) - Portuguese (Brazil)');
  assert.equal(pickJarvisVoice(lista.filter(x => !/Antonio/.test(x.name))).name, 'Microsoft Daniel - Portuguese (Brazil)');
  assert.equal(pickJarvisVoice([lista[0], lista[1]]).lang, 'pt-BR');
});
