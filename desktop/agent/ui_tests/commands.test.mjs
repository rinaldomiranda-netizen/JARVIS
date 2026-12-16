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
