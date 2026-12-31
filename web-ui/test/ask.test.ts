import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import type { ViteDevServer } from 'vite';
import { createAsk, formatValue, type Answer } from '../src/askApi.ts';
import { buttons, html, pageServer } from './pages.ts';

let server: ViteDevServer;
let pages: Record<string, (props: any) => any>;

before(async () => {
  server = await pageServer();
  pages = (await server.ssrLoadModule('/src/Ask.tsx')) as typeof pages;
});

after(() => server.close());

const answer = (parts: Partial<Answer>): Answer => ({
  topic: 'COMPANY_OVERVIEW',
  lines: [],
  sources: [],
  choices: [],
  missing: [],
  ...parts,
});

test('values are only formatted, keeping every digit', () => {
  assert.equal(formatValue('1234567.50', 'INR'), '₹ 12,34,567.50');
  assert.equal(formatValue('12.30', 'PERCENT'), '+ 12.30%');
  assert.equal(formatValue('2026-12-30', 'DATE'), '30 Dec 2026');
  assert.equal(formatValue('72.00', 'SCORE'), '72.00');
});

test('lines carry their source numbers, AI text a tag, and sources their links', () => {
  const page = html(pages.AnswerView, {
    onAsk: () => undefined,
    answer: answer({
      lines: [
        { text: 'Overall score', value: '72', unit: 'SCORE', writtenBy: 'CODE', sources: [1, 2] },
        { text: 'Sales grew', writtenBy: 'AI', sources: [3] },
      ],
      sources: [
        { n: 1, kind: 'SCORECARD', label: 'Scorecard of Example', href: '#/companies/1', asOf: '2026-12-30' },
        { n: 2, kind: 'STATEMENT_PAGE', label: 'Page 142', href: '/api/v1/documents/d/pages/142/image', asOf: null },
        { n: 3, kind: 'GLOSSARY', label: 'Our glossary', href: null, asOf: null },
      ],
      missing: [{ text: 'No price is stored', href: '#/funds' }],
    }),
  });

  assert.match(page, /Overall score.*72.*\[1\].*\[2\]/s);
  assert.match(page, /written by AI<\/span>.*Sales grew/s);
  assert.equal(page.split('written by AI').length, 2);
  assert.match(page, /<a href="#\/companies\/1">Scorecard of Example<\/a>.*as of 30 Dec 2026/s);
  assert.match(page, /<a href="\/api\/v1\/documents\/d\/pages\/142\/image" target="_blank" rel="noopener">Page 142/);
  assert.match(page, /Our glossary/);
  assert.doesNotMatch(page, /<a[^>]*>Our glossary/);
  assert.match(page, /No price is stored.*<a href="#\/funds"/s);
});

test('a question not understood offers choices, each asked at a click', () => {
  const asked: string[] = [];
  const props = {
    onAsk: (question: string) => asked.push(question),
    answer: answer({ topic: 'UNKNOWN', choices: [{ label: 'What is P/E?', question: 'what is pe' }] }),
  };

  assert.match(html(pages.AnswerView, props), /I did not understand that\. Try one of these\./);
  buttons(pages.AnswerView(props)).get('What is P/E?')!();
  assert.deepEqual(asked, ['what is pe']);
});

test('the page starts with what it promises and four examples', () => {
  const page = html(pages.Ask);

  assert.match(page, /Your question stays on this computer and is not saved\./);
  for (const example of ['What is P/E?', 'How are my investments doing?', 'Is the data up to date?', 'top equity funds']) {
    assert.ok(page.includes(example), example);
  }
  assert.match(page, /<input[^>]*maxLength="300"/);
});

test('the answer is kept, an example fills the box, and a failure keeps the question', async () => {
  let fail = false;
  const store = createAsk(async (question) => {
    if (fail) {
      throw new Error('no');
    }
    return answer({ topic: question });
  });

  await store.ask('first');
  assert.equal(store.get().answer?.topic, 'first');
  assert.equal(store.get().draft, 'first');
  fail = true;
  await store.ask('second');

  assert.deepEqual(store.get(), { draft: 'second', answer: null, busy: false, failed: true });
});

test('a late answer to an older question is dropped', async () => {
  const waiting: ((value: Answer) => void)[] = [];
  const store = createAsk(() => new Promise((resolve) => waiting.push(resolve)));

  const first = store.ask('first');
  const second = store.ask('second');
  waiting[1](answer({ topic: 'second' }));
  waiting[0](answer({ topic: 'first' }));
  await Promise.all([first, second]);

  assert.equal(store.get().answer?.topic, 'second');
});

test('a blank question is not sent', async () => {
  let sent = 0;
  const store = createAsk(async () => {
    sent++;
    return answer({});
  });

  await store.ask('  ');
  assert.equal(sent, 0);
});
