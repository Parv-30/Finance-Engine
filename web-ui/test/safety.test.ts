import assert from 'node:assert/strict';
import { readdirSync, readFileSync } from 'node:fs';
import { test } from 'node:test';

const root = new URL('../', import.meta.url);
const sources = [
  'index.html',
  ...['src', 'public'].flatMap((dir) =>
    readdirSync(new URL(`${dir}/`, root)).map((name) => `${dir}/${name}`),
  ),
].map((path) => ({ path, text: readFileSync(new URL(path, root), 'utf8') }));

test('nothing turns text into HTML', () => {
  for (const { path, text } of sources) {
    assert.doesNotMatch(text, /dangerouslySetInnerHTML|innerHTML|outerHTML|insertAdjacentHTML|document\.write/, path);
  }
});

test('nothing is named on another host', () => {
  for (const { path, text } of sources) {
    // The SVG namespace is a name, not an address that is loaded.
    assert.doesNotMatch(text.replaceAll('http://www.w3.org/2000/svg', ''), /(https?:)?\/\/[a-z0-9-]+\.[a-z]{2,}/i, path);
  }
});

test('the page has no inline script or style, which the security policy would block', () => {
  const page = sources.find((source) => source.path === 'index.html')!.text;
  assert.doesNotMatch(page, /<script(?![^>]*\ssrc=)[^>]*>|<style|\sstyle=|\son[a-z]+=/i);
});
