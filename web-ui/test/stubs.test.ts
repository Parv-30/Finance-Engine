import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import type { ViteDevServer } from 'vite';
import { html, pageServer } from './pages.ts';

let server: ViteDevServer;
let App: () => unknown;

before(async () => {
  server = await pageServer();
  App = (await server.ssrLoadModule('/src/App.tsx')).App;
});

after(() => server.close());

/** The app reads the address and the theme from the browser, which is not there in a test. */
function at(hash: string): string {
  Object.assign(globalThis, { window: { location: { hash } }, document: { documentElement: { dataset: {} } } });
  try {
    return html(App);
  } finally {
    Reflect.deleteProperty(globalThis, 'window');
    Reflect.deleteProperty(globalThis, 'document');
  }
}

test('the menu has Ask second and always has Engine', () => {
  const menu = at('#/').split('</nav>')[0];

  assert.deepEqual(
    [...menu.matchAll(/<a href="#\/[^"]*"[^>]*>([^<]+)/g)].map((match) => match[1]),
    ['Overview', 'Ask', 'Funds', 'Top funds', 'Investments', 'Companies', 'Shortlist', 'Review', 'Engine'],
  );
});

for (const [hash, name] of [
  ['#/ask', 'Ask'],
  ['#/engine', 'Engine'],
]) {
  test(`${name} has its page`, () => {
    const page = at(hash);

    assert.match(page, new RegExp(`<a href="${hash}" aria-current="page">${name}</a>`));
    assert.match(page, new RegExp(`<h1>${name}</h1>`));
    assert.doesNotMatch(page, /not built/);
  });
}

test('the Overview starts with the check for alerts and has no other strip', () => {
  const page = at('#/');

  assert.match(page, /<main class="wrap"><p class="lab" role="status">Checking for alerts/);
  assert.doesNotMatch(page, /your decision/);
});
