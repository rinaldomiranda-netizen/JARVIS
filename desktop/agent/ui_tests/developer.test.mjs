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

test('nenhum campo secreto é "type=password": o navegador não guarda nem enche a senha sozinho', () => {
  const js = read('../ui/js/modules.js');
  const html = read('../dashboard.html');
  assert.doesNotMatch(js, /type: 'password'/);
  assert.doesNotMatch(html, /type="password"/);
  assert.match(js, /function secretInput/);
  const css = read('../ui/css/hud.css');
  assert.match(css, /\.field\.secret, #token \{ -webkit-text-security: disc;/);
});

test('se a sessão do Desenvolvedor acabar, a área volta para a senha (nunca fica em "Carregando…")', () => {
  const js = read('../ui/js/modules.js');
  assert.match(js, /forgetDeveloper\(devNotice \|\| 'Não consegui abrir a área agora/);
  assert.match(js, /error\.status === 401 \|\| error\.status === 503/);
  assert.match(read('../ui/js/app.js'), /onAuthLost\(detail => \{\r?\n  stopSession\(\);\r?\n  session = null;\r?\n  modules\.forgetDeveloper\(\);/);
});

test('a memória não aparece mais fixa como "não conectada" e tem lugar em Ajustes', () => {
  const app = read('../ui/js/app.js');
  assert.doesNotMatch(app, /val: 'não conectada'/);
  assert.match(app, /function memorySubsystem/);
  const mod = read('../ui/js/modules.js');
  assert.match(mod, /MEMÓRIA DO JARVIS/);
  assert.match(mod, /ctx\.api\('\/memoria'/);
});
