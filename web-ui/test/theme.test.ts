import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { runInNewContext } from 'node:vm';

// The script runs before the first paint, so it is a plain file rather than part of the bundle.
const script = readFileSync(new URL('../public/theme.js', import.meta.url), 'utf8');

function load(stored: string | null, systemDark: boolean, storageBroken = false) {
  const store = new Map(stored === null ? [] : [['fe-theme', stored]]);
  const root = { dataset: {} as Record<string, string> };
  const window: Record<string, any> = {};
  const fail = () => {
    throw new Error('blocked');
  };
  runInNewContext(script, {
    window,
    document: { documentElement: root },
    matchMedia: () => ({ matches: systemDark }),
    localStorage: storageBroken
      ? { getItem: fail, setItem: fail }
      : { getItem: (k: string) => store.get(k) ?? null, setItem: (k: string, v: string) => store.set(k, v) },
  });
  return { root, store, window };
}

test('the first visit follows the system setting and stores nothing', () => {
  assert.equal(load(null, true).root.dataset.theme, 'dark');
  const light = load(null, false);
  assert.equal(light.root.dataset.theme, 'light');
  assert.equal(light.store.size, 0);
});

test('a remembered choice wins over the system setting', () => {
  assert.equal(load('light', true).root.dataset.theme, 'light');
  assert.equal(load('dark', false).root.dataset.theme, 'dark');
  assert.equal(load('purple', false).root.dataset.theme, 'light');
});

test('the switch changes the theme and remembers it', () => {
  const page = load(null, false);

  assert.equal(page.window.toggleTheme(), 'dark');
  assert.equal(page.root.dataset.theme, 'dark');
  assert.equal(page.store.get('fe-theme'), 'dark');
  assert.equal(page.window.toggleTheme(), 'light');
});

test('blocked storage does not stop the theme or the switch', () => {
  const page = load(null, true, true);

  assert.equal(page.root.dataset.theme, 'dark');
  assert.equal(page.window.toggleTheme(), 'light');
});
