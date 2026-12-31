import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createElement, type ComponentType } from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { createServer, type ViteDevServer } from 'vite';

// Node cannot read TSX, so the build tool turns the page into something it can.
let server: ViteDevServer;
let App: ComponentType;

before(async () => {
  server = await createServer({
    root: fileURLToPath(new URL('../', import.meta.url)),
    appType: 'custom',
    logLevel: 'silent',
    server: { middlewareMode: true, hmr: false, watch: null, ws: false },
  });
  App = (await server.ssrLoadModule('/src/App.tsx')).App as ComponentType;
});

after(() => server.close());

/** The app reads the address and the theme from the browser, which is not there in a test. */
function at(hash: string): string {
  Object.assign(globalThis, { window: { location: { hash } }, document: { documentElement: { dataset: {} } } });
  try {
    return renderToStaticMarkup(createElement(App));
  } finally {
    Reflect.deleteProperty(globalThis, 'window');
    Reflect.deleteProperty(globalThis, 'document');
  }
}

for (const [hash, name] of [
  ['#/ask', 'Ask'],
  ['#/engine', 'Engine'],
]) {
  test(`${name} has a menu entry and a page that says it is not built`, () => {
    const html = at(hash);

    assert.match(html, new RegExp(`<a href="${hash}" aria-current="page">${name}</a>`));
    assert.match(html, new RegExp(`<h1>${name}</h1>`));
    assert.match(html, /This page is not built yet\./);
  });
}

test('the Overview starts with the place for alerts', () => {
  assert.match(at('#/'), /<main class="wrap"><p class="lab">Alerts are not built yet\.<\/p>/);
});
