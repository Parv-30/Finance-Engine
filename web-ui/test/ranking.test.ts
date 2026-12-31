import assert from 'node:assert/strict';
import { beforeEach, test } from 'node:test';
import { fundRankings } from '../src/api.ts';
import { GROUPS, leftOut, LIMITS, MEASURES, riskFacts } from '../src/ranking.ts';

let urls: string[] = [];

beforeEach(() => {
  urls = [];
  globalThis.fetch = async (url) => {
    urls.push(String(url));
    return new Response('{}', { status: 200 });
  };
});

test('the top 20 of a group are asked for, with a category only when one is chosen', async () => {
  await fundRankings('EQUITY', '');
  await fundRankings('INDEX_AND_OTHER', "Children's & more");

  assert.deepEqual(urls, [
    '/api/v1/research/fund-rankings?group=EQUITY&limit=20',
    "/api/v1/research/fund-rankings?group=INDEX_AND_OTHER&category=Children's%20%26%20more&limit=20",
  ]);
});

test('there are four groups', () => {
  assert.deepEqual(
    GROUPS.map((group) => group.id),
    ['EQUITY', 'HYBRID', 'DEBT', 'INDEX_AND_OTHER'],
  );
});

test('every reason has its own words, in a fixed order, and a count of none is not listed', () => {
  const rows = leftOut(
    {
      SMALL_CATEGORY: 8,
      PRICE_JUMP: 7,
      INCOMPLETE: 6,
      NOT_CURRENT: 5,
      SHORT_HISTORY: 4,
      UNCLAIMED: 3,
      NO_PLAN_OR_OPTION: 2,
      ETF: 1,
    },
    9,
  );

  assert.deepEqual(
    rows.map((row) => row.count),
    [1, 2, 3, 4, 5, 6, 7, 8, 9],
  );
  assert.equal(new Set(rows.map((row) => row.reason)).size, 9);
  for (const { reason } of rows) {
    assert.doesNotMatch(reason, /_/);
  }
  assert.deepEqual(leftOut({ ETF: 0 }, 0), []);
});

test('a reason the site does not know is still counted', () => {
  assert.deepEqual(leftOut({ NEW_REASON: 2 } as object, 0), [{ reason: 'NEW_REASON', count: 2 }]);
});

test('each measure in a row is explained', () => {
  assert.deepEqual(
    MEASURES.map((measure) => measure.name),
    [
      'Group place',
      'Rank in category',
      'Score',
      '5-year return',
      '3-year return',
      'Worst fall',
      'Completeness',
      'Volatility',
      'Rolling 1-year returns',
      'Time to recover',
    ],
  );
  assert.ok(MEASURES.every((measure) => measure.help.length > 20));
});

test('the further measures are put into plain words', () => {
  assert.deepEqual(
    riskFacts({ volatility: '14.44', lowestYearReturn: '-20.00', middleYearReturn: '8.20', recoveryDays: 183 }),
    ['Volatility 14.44%', 'Rolling 1-year returns: lowest -20.00%, middle 8.20%', 'Time to recover: 183 days'],
  );
  assert.deepEqual(
    riskFacts({ volatility: null, lowestYearReturn: null, middleYearReturn: null, recoveryDays: null }),
    [
      'Volatility: not enough prices',
      'Rolling 1-year returns: not enough prices',
      'Time to recover: not yet back to its earlier high',
    ],
  );
  assert.equal(
    riskFacts({ volatility: '0.00', lowestYearReturn: '0.00', middleYearReturn: '0.00', recoveryDays: 0 })[2],
    'Time to recover: no fall to recover from',
  );
  assert.equal(riskFacts({ recoveryDays: 1 }).at(-1), 'Time to recover: 1 day');
  assert.deepEqual(riskFacts({}), []);
});

test('the limits of the list are all said', () => {
  const text = LIMITS.join(' ');

  for (const point of [/do not predict/, /closed/, /2020/, /risk/, /tax/, /not investment advice/]) {
    assert.match(text, point);
  }
});
