import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import type { ViteDevServer } from 'vite';
import { interestsClient, type TopicTag } from '../src/interestsApi.ts';
import { buttons, html, pageServer } from './pages.ts';

let server: ViteDevServer;
let save: Record<string, any>;
let companyPage: Record<string, any>;
let fundCard: Record<string, any>;
let itemName: Record<string, any>;
let Failed: new (status: number) => Error;

before(async () => {
  server = await pageServer();
  save = await server.ssrLoadModule('/src/SaveButton.tsx');
  companyPage = await server.ssrLoadModule('/src/CompanyPage.tsx');
  fundCard = await server.ssrLoadModule('/src/FundCard.tsx');
  itemName = await server.ssrLoadModule('/src/forYou/ItemName.tsx');
  ({ Failed } = (await server.ssrLoadModule('/src/api.ts')) as any);
});

after(() => server.close());

const company = { type: 'COMPANY' as const, id: 'c1' };
const refuse = async () => {
  throw new Error('no');
};

test('an open is recorded, and a failed one is silent', async () => {
  const sent: unknown[] = [];
  await save.recordOpen(company, { record: async (kind: string, item: unknown) => void sent.push([kind, item]) });
  await save.recordOpen(company, { record: refuse });

  assert.deepEqual(sent, [['OPENED', company]]);
});

test('Save records the item and then reads Saved', async () => {
  const sent: unknown[] = [];
  const states: string[] = [];
  await save.saveItem(company, (state: string) => states.push(state), { record: async (kind: string) => void sent.push(kind) });

  assert.deepEqual(sent, ['SAVED']);
  assert.deepEqual(states, ['sending', 'saved']);
  assert.match(html(save.SaveView, { state: 'saved' }), /disabled="">Saved</);
});

test('only a failed Save says so', async () => {
  const states: string[] = [];
  await save.saveItem(company, (state: string) => states.push(state), { record: refuse });

  assert.deepEqual(states, ['sending', 'failed']);
  assert.match(html(save.SaveView, { state: 'failed' }), />Save<.*Not saved\. Try again\./s);
  assert.doesNotMatch(html(save.SaveView, { state: 'idle' }), /Not saved/);
});

test('the company page and the fund card have Save', () => {
  const page = html(companyPage.CompanyPage, {
    company: { id: 'c1', name: 'Example Grid Ltd', industry: 'GENERAL', status: 'LISTED', symbol: null, note: null, isins: [] },
    theme: 'light',
  });
  assert.match(page, /<h1>Example Grid Ltd<\/h1><span[^>]*><button[^>]*>Save</);

  const card = html(fundCard.FundCard, {
    fund: directGrowth,
    theme: 'light',
  });
  assert.match(card, /<h2>Example Energy Fund<\/h2><span[^>]*><button[^>]*>Save</);
});

const directGrowth = { schemeCode: 101, name: 'Example Energy Fund', plan: 'Direct Plan', option: 'Growth Option', isinGrowth: null };

test('only a Direct Growth fund has Save and is recorded when opened', () => {
  assert.deepEqual(fundCard.savable(directGrowth), { type: 'FUND', id: '101' });
  assert.ok(fundCard.savable({ ...directGrowth, plan: 'DIRECT', option: 'Cumulative' }));

  for (const [plan, option] of [
    ['Regular Plan', 'Growth'],
    ['Direct', 'IDCW'],
    ['Direct', 'Dividend Growth'],
    ['Direct', 'Unclaimed Growth'],
    [null, 'Growth'],
    ['Direct', null],
  ]) {
    const fund = { ...directGrowth, plan, option };
    assert.equal(fundCard.savable(fund), null, `${plan} ${option}`);
    assert.doesNotMatch(html(fundCard.FundCard, { fund, theme: 'light' }), />Save</);
  }
});

test('a fund the server does not know cannot be saved, and no retry is offered', async () => {
  const states: string[] = [];
  const gone = async () => {
    throw new Failed(404);
  };
  await save.saveItem({ type: 'FUND', id: '101' }, (state: string) => states.push(state), { record: gone });

  assert.deepEqual(states, ['sending', 'unsavable']);
  const view = html(save.SaveView, { state: 'unsavable' });
  assert.match(view, /This fund cannot be saved/);
  assert.doesNotMatch(view, /<button|Try again/);
});

test('a company that is not found keeps the retry', async () => {
  const states: string[] = [];
  await save.saveItem(company, (state: string) => states.push(state), {
    record: async () => {
      throw new Failed(404);
    },
  });

  assert.deepEqual(states, ['sending', 'failed']);
});

test('a fund opened from For you is shown as Direct Growth, with Save', () => {
  let opened: any;
  const link = itemName.ItemName({
    item: { type: 'FUND', id: '101', name: 'Example Energy Fund' },
    onOpenFund: (fund: unknown) => (opened = fund),
  });
  link.props.onClick();

  const card = html(fundCard.FundCard, { fund: opened, theme: 'light' });
  assert.match(card, />Save</);
  assert.match(card, /Direct \u00b7 Growth \u00b7 Code 101/);
});

const all = [
  { slug: 'power', name: 'Power and energy' },
  { slug: 'banking', name: 'Banking' },
];
const seeded: TopicTag = { topic: 'power', source: 'SEED_FILE', detail: 'annual report, page 12' };

async function topics(over: object = {}) {
  let tags: TopicTag[] = [seeded];
  const sent: unknown[] = [];
  const store = companyPage.createCompanyTopics('c1', {
    profile: async () => ({ topics: all }),
    companyTopics: async () => tags,
    setCompanyTopics: async (id: string, wanted: string[]) => {
      sent.push([id, wanted]);
      tags = wanted.map((topic) => (topic === 'power' ? seeded : { topic, source: 'OWNER', detail: '' }));
    },
    ...over,
  });
  await store.load();
  return { store, sent };
}

const view = (store: any) => html(companyPage.TopicsView, { state: store.get(), actions: store });

test('the topics are one line, with sources only while editing', async () => {
  const { store } = await topics();

  assert.match(view(store), /Power and energy.*>Edit topics</s);
  assert.doesNotMatch(view(store), /Banking|annual report/);

  store.edit();
  assert.match(view(store), /checked="".*Power and energy.*Tagged: annual report, page 12.*Banking.*>Done<.*>Cancel</s);
});

test('Done stores the ticked topics and Cancel stores nothing', async () => {
  const { store, sent } = await topics();
  store.edit();
  store.toggle('banking');
  store.cancel();
  assert.deepEqual(sent, []);
  assert.doesNotMatch(view(store), /Banking/);

  store.edit();
  store.toggle('banking');
  await store.done();
  assert.deepEqual(sent, [['c1', ['power', 'banking']]]);
  assert.match(view(store), /Power and energy · Banking/);

  store.edit();
  assert.match(view(store), /Tagged by you/);
});

test('a company without a topic says so', async () => {
  const { store } = await topics({ companyTopics: async () => [] });

  assert.match(view(store), /No topic yet.*Edit topics/s);
});

test('topics that cannot be loaded leave the page as it is', async () => {
  const { store } = await topics({ companyTopics: refuse });

  assert.equal(view(store), '');
});

test('topics that cannot be saved stay ticked and say so', async () => {
  const { store } = await topics({ setCompanyTopics: refuse });
  store.edit();
  store.toggle('banking');
  await store.done();

  assert.match(view(store), /Banking.*>Done<.*Not saved\. Try again\./s);
});

test('the client asks for and replaces the topics of one company', async () => {
  const sent: unknown[] = [];
  Object.assign(globalThis, { document: { cookie: 'XSRF-TOKEN=t' } });
  const real = globalThis.fetch;
  globalThis.fetch = (async (url: string, init: RequestInit = {}) => {
    sent.push([init.method ?? 'GET', url, init.body]);
    return new Response('');
  }) as typeof fetch;
  try {
    await interestsClient.companyTopics('c 1');
    await interestsClient.setCompanyTopics('c 1', ['banking']);
  } finally {
    globalThis.fetch = real;
    Reflect.deleteProperty(globalThis, 'document');
  }

  assert.deepEqual(sent, [
    ['GET', '/api/v1/companies/c%201/topics', undefined],
    ['PUT', '/api/v1/companies/c%201/topics', '{"topics":["banking"]}'],
  ]);
});
