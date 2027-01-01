import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';

const read = (path: string) => readFileSync(new URL(`../${path}`, import.meta.url), 'utf8');

test('the header and the browser tab carry the site name', () => {
  assert.match(read('src/App.tsx'), /<span className="brand">Parv Finance Gallery<\/span>/);
  assert.match(read('index.html'), /<title>Parv Finance Gallery<\/title>/);
});

test('the header spans the window, so the name sits at its left edge', () => {
  assert.match(read('src/App.tsx'), /<header>\s*<div className="bar">/);
});

test('the page links follow the name, and only the theme button is at the far right', () => {
  const styles = read('src/styles.css').replace(/\r/g, '');
  const rule = (selector: string) => styles.match(new RegExp(`\\n${selector} \\{([^}]*)\\}`))![1];
  assert.match(rule('\\.brand'), /margin-right: 24px/);
  assert.match(rule('nav'), /gap: 4px 34px/);
  assert.match(rule('\\.theme'), /margin-left: auto/);
});

test('the links close up on a laptop screen, so that the header stays one row', () => {
  const styles = read('src/styles.css').replace(/\r/g, '');
  assert.match(styles, /@media \(max-width: 1440px\) \{\n  \.bar \{\n    column-gap: 24px;\n  \}\n\n  nav \{\n    column-gap: 22px;/);
});
