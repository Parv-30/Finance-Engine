import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { after, before, test } from 'node:test';
import type { ViteDevServer } from 'vite';
import { buttons, html, pageServer } from './pages.ts';

let server: ViteDevServer;
let pages: Record<string, (props: any) => any>;

before(async () => {
  server = await pageServer();
  pages = (await server.ssrLoadModule('/src/Investments.tsx')) as typeof pages;
});

after(() => server.close());

const view = (props: object = {}) => ({
  asking: false,
  blocked: false,
  onAsk: () => undefined,
  onStart: () => undefined,
  ...props,
});

test('past prices are loaded only after the owner confirms, and the risk is stated first', () => {
  const done: string[] = [];
  const props = view({ onAsk: (asking: boolean) => done.push(`ask ${asking}`), onStart: () => done.push('start') });

  buttons(pages.LoadPastPrices(props)).get('Load past prices')!();
  assert.deepEqual(done, ['ask true']);

  const asking = { ...props, asking: true };
  assert.match(html(pages.LoadPastPrices, asking), /own risk/);
  buttons(pages.LoadPastPrices(asking)).get('Yes, load them')!();
  assert.deepEqual(done, ['ask true', 'start']);
});

test('a refusal is told in plain words', () => {
  assert.equal(pages.loadRefusal('A job is unfinished' as never), 'Past prices or a reload is already running. Wait for it to finish.' as never);
  assert.match(pages.loadRefusal('Backfill is switched off' as never) as never, /switched off/);
});

test('the menu gap leaves the theme button on the same row of the 1200px page', () => {
  const styles = readFileSync(new URL('../src/styles.css', import.meta.url), 'utf8');

  assert.match(styles, /\n\.wrap \{[^}]*max-width: 1200px;/);
  assert.match(styles, /\nnav \{[^}]*gap: 4px 28px;/);
  assert.match(styles, /\n\.bar \{[^}]*gap: 12px 32px;/);
});
