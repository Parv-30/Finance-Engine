import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import type { ViteDevServer } from 'vite';
import { loadAlerts } from '../src/alertsApi.ts';
import { html, pageServer } from './pages.ts';

let server: ViteDevServer;
let view: (props: any) => unknown;

before(async () => {
  server = await pageServer();
  view = (await server.ssrLoadModule('/src/Alerts.tsx')).AlertsView;
});

after(() => server.close());

const alert = (title: string, severity = 'ACT', asOf: string | null = null) => ({
  kind: 'ANY',
  severity,
  title,
  whatToDo: `do ${title}`,
  href: '#/engine',
  asOf,
});

const shown = (alerts: object[] | null, failed = false) => html(view, { alerts, failed });

test('each alert has its title, what to do, its date and a link to its page', () => {
  const page = shown([alert('Prices are old', 'ACT', '2026-12-20'), alert('A fund fell', 'KNOW')]);

  assert.match(page, /Needs you.*Prices are old.*do Prices are old.*20 Dec 2026.*href="#\/engine".*Worth knowing.*A fund fell/s);
});

test('a group with nothing has no heading, and nothing at all shows nothing', () => {
  assert.doesNotMatch(shown([alert('one')]), /Worth knowing/);
  assert.equal(shown([]), '');
});

test('three show in each group and the rest on request', () => {
  const page = shown(['a', 'b', 'c', 'd', 'e'].map((name) => alert(`title ${name}`)));

  assert.ok(page.includes('title c'));
  assert.ok(!page.includes('title d'));
  assert.match(page, /<button[^>]*>Show 2 more</);
});

test('checking is said, and a failed check is never an all clear', () => {
  assert.match(shown(null), /Checking for alerts/);
  assert.match(shown(null, true), /role="alert">Alerts could not be checked\. This is not an all clear\./);
  // an older answer says nothing about now
  assert.match(shown([], true), /not an all clear/);
});

test('an answer that is not a list is a failed check', async () => {
  for (const body of ['', '{}', 'null']) {
    globalThis.fetch = async () => new Response(body, { status: 200 });
    await assert.rejects(loadAlerts(), body);
  }
  globalThis.fetch = async () => new Response('[]', { status: 200 });
  assert.deepEqual(await loadAlerts(), []);
});
