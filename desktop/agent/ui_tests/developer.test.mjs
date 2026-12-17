// O acesso ao Desenvolvedor RMD fica visível na tela principal (node --test).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const read = path => readFileSync(new URL(path, import.meta.url), 'utf8');

test('a tela principal tem o botão DESENVOLVEDOR RMD', () => {
  const html = read('../dashboard.html');
  assert.match(html, /id="btn-dev"/);
  assert.match(html, /DESENVOLVEDOR RMD/);
  assert.doesNotMatch(html, /Criador/i);
});

test('o botão abre direto a área do Desenvolvedor', () => {
  assert.match(read('../ui/js/app.js'), /\$\('btn-dev'\)\.addEventListener\('click', \(\) => modules\.openDeveloper\(\)\)/);
  assert.match(read('../ui/js/modules.js'), /openDeveloper\(\)/);
});

test('a senha não aparece como dica na tela', () => {
  const js = read('../ui/js/modules.js');
  assert.doesNotMatch(js, /1234/);
  assert.doesNotMatch(read('../dashboard.html'), /1234/);
});

test('campos de texto e senha dentro de um rótulo não viram chavinha', () => {
  const css = readFileSync(new URL('../ui/css/hud.css', import.meta.url), 'utf8');
  assert.doesNotMatch(css, /\.toggle input \{/);
  assert.match(css, /\.toggle input\[type="checkbox"\] \{/);
});
