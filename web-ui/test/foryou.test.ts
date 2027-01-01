import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import type { ViteDevServer } from 'vite';
import { createForYou, type ForYouState } from '../src/forYou/store.ts';
import type { InterestsClient, Profile, Suggestion, SuggestionList } from '../src/interestsApi.ts';
import { buttons, html, pageServer } from './pages.ts';

let server: ViteDevServer;
let ForYouView: (props: any) => any;

before(async () => {
  server = await pageServer();
  ForYouView = (await server.ssrLoadModule('/src/forYou/ForYouScreen.tsx')).ForYouView;
});

after(() => server.close());

const grid: Suggestion = {
  type: 'COMPANY',
  id: 'c1',
  name: 'Example Grid Ltd',
  match: '0.375',
  reason: 'Tagged: annual report, page 12\nFrom your hint, 3 opens, 1 save',
  path: [
    { kind: 'INTEREST', label: 'Clean energy' },
    { kind: 'RELATED', label: 'Power and energy' },
    { kind: 'ITEM', label: 'Example Grid Ltd' },
  ],
};
const company = (n: number): Suggestion => ({ ...grid, id: `c${n}`, name: `Company ${n}` });
const fund: Suggestion = { ...grid, type: 'FUND', id: '101', name: 'Example Energy Fund' };

const profile = (parts: Partial<Profile> = {}): Profile => ({
  topics: [
    { slug: 'clean-energy', name: 'Clean energy' },
    { slug: 'banking', name: 'Banking' },
  ],
  learned: [{ topic: 'clean-energy', strength: '6', share: '0.75', counts: { HINT: 1, OPEN: 3, SAVE: 1 } }],
  saved: [],
  dismissed: [],
  graph: { state: 'OFF', lastSynced: null },
  ...parts,
});
const list = (items: Suggestion[], untaggedCompanies = 0, fundsLoaded = true): SuggestionList => ({ method: 'SIMPLE', untaggedCompanies, fundsLoaded, items });

function client(over: Partial<InterestsClient> = {}) {
  const calls: unknown[][] = [];
  const api: InterestsClient = {
    profile: async () => profile(),
    suggestions: async (type) => list(type === 'COMPANY' ? [grid] : [fund]),
    companyTopics: async () => [],
    setCompanyTopics: async () => {},
    match: async (text) => (calls.push(['match', text]), { topics: ['banking'], matchedBy: 'WORDS' }),
    setHint: async (topics) => void calls.push(['setHint', topics]),
    record: async (kind, item) => void calls.push(['record', kind, item.type, item.id]),
    reset: async () => void calls.push(['reset']),
    rebuild: async () => void calls.push(['rebuild']),
    ...over,
  };
  return { api, calls };
}

async function loaded(over: Partial<InterestsClient> = {}) {
  const { api, calls } = client(over);
  const later: (() => void)[] = [];
  const store = createForYou(api, (run) => later.push(run));
  await store.load();
  return { store, calls, later };
}

const view = (state: ForYouState, actions: object = {}) => html(ForYouView, { state, actions });

test('cards show a name, the path and three actions, with the reason only behind Why', async () => {
  const { store } = await loaded();
  const page = view(store.get());

  assert.match(page, /<h1>For you<\/h1>.*Matches your interests\. Not advice\./s);
  assert.match(page, /<a href="#\/companies\/c1">Example Grid Ltd<\/a>/);
  assert.match(page, /Clean energy → Power and energy/);
  assert.match(page, />Why\?<.*>Save<.*>Not for me</s);
  assert.match(page, /Equal matches are ordered by past returns\./);
  assert.doesNotMatch(page, /annual report/);
  assert.doesNotMatch(page, /recommend|\bbuy\b|\bbest\b/i);

  store.toggleWhy('COMPANY:c1');
  const open = view(store.get());
  assert.match(open, />Close</);
  assert.match(open, /your interest.*related.*company.*Tagged: annual report, page 12/s);
});

test('three cards show until Show more', async () => {
  const { store } = await loaded({ suggestions: async (type) => list(type === 'COMPANY' ? [1, 2, 3, 4].map(company) : []) });

  assert.doesNotMatch(view(store.get()), /Company 4/);
  store.showMore('COMPANY');
  assert.match(view(store.get()), /Company 4/);
  assert.doesNotMatch(view(store.get()), /Show more/);
});

test('empty states are one line each', async () => {
  const none = await loaded({ profile: async () => profile({ learned: [] }), suggestions: async () => list([]) });
  assert.match(view(none.store.get()), /Tell me what you are curious about\./);
  assert.doesNotMatch(view(none.store.get()), /<h2>Companies|What I have learned/);

  const empty = await loaded({ suggestions: async (type) => list([], type === 'COMPANY' ? 4 : 0) });
  const page = view(empty.store.get());
  assert.match(page, /No loaded company matches yet\./);
  assert.match(page, /4 companies have no topic yet\./);
  assert.match(page, /No fund matches yet\./);
  assert.doesNotMatch(page, /past returns/);

  const unloaded = await loaded({ suggestions: async () => list([], 0, false) });
  assert.match(view(unloaded.store.get()), /Funds appear after fund history is loaded\./);
});

test('a failed load says so', async () => {
  const { store } = await loaded({
    profile: async () => {
      throw new Error('no');
    },
  });

  assert.match(view(store.get()), /Suggestions could not load\. Try again\./);
});

test('Find only proposes chips; Save interests stores them', async () => {
  const { store, calls } = await loaded();
  assert.match(view(store.get()), /Clean energy ×/);
  assert.doesNotMatch(view(store.get()), /Save interests|Ask the AI/);

  store.setText('banks');
  await store.find();
  assert.match(view(store.get()), /Banking ×.*Save interests/s);
  assert.deepEqual(calls, [['match', 'banks']]);

  await store.saveHint();
  assert.deepEqual(calls[1], ['setHint', ['banking']]);
  assert.match(view(store.get()), /Banking ×/);
  assert.doesNotMatch(view(store.get()), /Save interests/);
});

test('a hint that matches nothing opens the topic list, and five topics is the limit', async () => {
  const { store } = await loaded({ match: async () => ({ topics: [], matchedBy: 'WORDS' }) });
  store.setText('zzz');
  await store.find();

  assert.equal(store.get().adding, true);
  assert.match(view(store.get()), />Banking</);
  ['a', 'b', 'c', 'd', 'e', 'f'].forEach((slug) => store.addTopic(slug));
  assert.equal(store.get().chips?.length, 5);
});

test('Not for me leaves "Hidden. Undo" even after the server drops the card', async () => {
  let dropped = false;
  const { store, calls, later } = await loaded({
    suggestions: async (type) => list(type === 'COMPANY' && !dropped ? [grid, company(2)] : []),
  });

  await store.record('DISMISSED', grid);
  dropped = true;
  assert.equal(later.length, 1);
  await store.load();
  assert.match(view(store.get()), /Hidden\. <button[^>]*>Undo/);
  assert.doesNotMatch(view(store.get()), /Example Grid Ltd<\/a>/);

  await store.record('UNDISMISSED', grid);
  assert.deepEqual(calls.map((call) => call[1]), ['DISMISSED', 'UNDISMISSED']);
});

test('saved items leave the list and can be unsaved', async () => {
  const saved = [{ type: 'COMPANY' as const, id: 'c1', name: 'Example Grid Ltd' }];
  const { store } = await loaded({ profile: async () => profile({ saved }) });
  const page = view(store.get());

  assert.match(page, /No loaded company matches yet\./);
  assert.match(page, /Saved \(1\).*Example Grid Ltd.*Unsave/s);
});

test('a failed Save says so and changes nothing else', async () => {
  const { store, later } = await loaded({
    record: async () => {
      throw new Error('no');
    },
  });
  await store.record('SAVED', grid);

  assert.match(view(store.get()), /Example Grid Ltd.*Not saved\. Try again\./s);
  assert.equal(later.length, 0);
});

test('what was learned shows shares, counts, hidden items and the graph status', async () => {
  const dismissed = [{ type: 'FUND' as const, id: '101', name: 'Example Energy Fund' }];
  const off = await loaded({ profile: async () => profile({ dismissed }) });
  const page = view(off.store.get());
  assert.match(page, /What I have learned/);
  assert.match(page, /<rect class="fill" width="0.75"/);
  assert.match(page, /75%/);
  assert.match(page, /Hint, 3 opens, 1 save/);
  assert.match(page, /Hidden \(1\).*Undo/s);
  assert.match(page, /Using the simple method \(Neo4j is off\)/);
  assert.doesNotMatch(page, /Rebuild/);

  for (const [state, line] of [
    ['UNAVAILABLE', /Using the simple method \(Neo4j cannot be reached\).*Rebuild/s],
    ['BEHIND', /Catching up.*Rebuild/s],
    ['IN_SYNC', /Up to date, \d\d:\d\d.*Rebuild/s],
  ] as const) {
    const other = await loaded({ profile: async () => profile({ graph: { state, lastSynced: '2027-01-01T05:12:00Z' } }) });
    assert.match(view(other.store.get()), line);
  }
});

test('Erase asks once before it erases', async () => {
  const { store, calls } = await loaded();
  assert.doesNotMatch(view(store.get()), /cannot be undone/);
  store.confirmErase(true);
  assert.match(view(store.get()), /Erase your hint, saves, hidden items and what was learned\? Company topics stay\. This cannot be undone\./);
  assert.deepEqual(calls, []);

  await store.erase();
  assert.deepEqual(calls, [['reset']]);
  assert.equal(store.get().confirming, false);
});

test('the buttons of a card act on that card', async () => {
  const { store } = await loaded();
  const done: unknown[] = [];
  const found = buttons(
    ForYouView({
      state: store.get(),
      actions: { toggleWhy: (key: string) => done.push(key), record: (kind: string) => done.push(kind) },
    }),
  );
  found.get('Why?')!();
  found.get('Save')!();
  found.get('Not for me')!();

  // The fund card comes last, so it is the one kept under each label.
  assert.deepEqual(done, ['FUND:101', 'SAVED', 'DISMISSED']);
});

test('the client sends the requests of RFC 0008 with the token', async () => {
  const sent: [string, string, string | undefined, string | undefined][] = [];
  const { interestsClient } = await import('../src/interestsApi.ts');
  Object.assign(globalThis, { document: { cookie: 'XSRF-TOKEN=t' } });
  const real = globalThis.fetch;
  globalThis.fetch = (async (url: string, init: RequestInit = {}) => {
    sent.push([init.method ?? 'GET', url, (init.headers as Record<string, string>)?.['X-XSRF-TOKEN'], init.body as string]);
    return new Response('');
  }) as typeof fetch;
  try {
    await interestsClient.profile();
    await interestsClient.suggestions('FUND');
    await interestsClient.match('solar');
    await interestsClient.setHint(['banking']);
    await interestsClient.record('SAVED', { type: 'COMPANY', id: 'c1' });
    await interestsClient.reset();
    await interestsClient.rebuild();
  } finally {
    globalThis.fetch = real;
    Reflect.deleteProperty(globalThis, 'document');
  }

  assert.deepEqual(sent, [
    ['GET', '/api/v1/interests', undefined, undefined],
    ['GET', '/api/v1/suggestions?type=FUND&limit=20', undefined, undefined],
    ['POST', '/api/v1/interests/hint/match', 't', '{"text":"solar","useModel":false}'],
    ['PUT', '/api/v1/interests/hint', 't', '{"topics":["banking"]}'],
    ['POST', '/api/v1/interests/activity', 't', '{"kind":"SAVED","type":"COMPANY","id":"c1"}'],
    ['DELETE', '/api/v1/interests', 't', undefined],
    ['POST', '/api/v1/interests/graph/rebuild', 't', undefined],
  ]);
});
