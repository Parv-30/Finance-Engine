import assert from 'node:assert/strict';
import { test } from 'node:test';
import type { HeldRow } from '../src/api.ts';
import {
  acceptWarning,
  arrivedText,
  confirmStands,
  goneRefusals,
  openCount,
  openRows,
  readLine,
  rejectWarning,
  whyHeld,
} from '../src/review.ts';

const LATEST = '119551;INF1;-;Sample Fund;Direct;Growth; 84.1200 ;22-Dec-2026';

const row = (over: Partial<HeldRow> = {}): HeldRow => ({
  id: 1,
  reason: 'differs from the stored NAV',
  fileSha256: 'a',
  lineNumber: 2,
  rawLine: LATEST,
  heldAt: '2026-12-23T04:10:09Z',
  resolution: null,
  acceptable: true,
  ...over,
});

test('the fund, date and price that arrived are read from the line', () => {
  assert.deepEqual(readLine(LATEST), { code: 119551, date: '2026-12-22', price: '84.1200' });
});

test('a line with the wrong number of fields still names its fund and date, but no price', () => {
  assert.deepEqual(readLine('119551;x;5-Dec-2026'), { code: 119551, date: null, price: null });
  assert.deepEqual(readLine('119551;x;05-Dec-2026'), { code: 119551, date: '2026-12-05', price: null });
});

test('what cannot be read is left empty rather than guessed', () => {
  assert.deepEqual(readLine('abc;;;;;;N.A.;31-Foo-2026'), { code: null, date: null, price: 'N.A.' });
  assert.equal(readLine('1;;;;;;5;31-Feb-2026').date, null);
});

test('only undecided rows are open, and their number is shown beside the menu', () => {
  const rows = [row(), row({ id: 2, resolution: 'REJECTED' }), row({ id: 3, resolution: 'ACCEPTED' })];

  assert.deepEqual(openRows(rows).map((open) => open.id), [1]);
  assert.equal(openCount(rows, 200), '1');
  assert.equal(openCount([], 200), null);
  assert.equal(openCount([row(), row({ id: 2 })], 2), '2+');
});

test('each reason is said in plain words, and an unknown one is shown as it came', () => {
  assert.match(whyHeld('differs from the stored NAV'), /different from the one already saved/);
  assert.match(whyHeld('zero NAV after a real price'), /price of zero/);
  assert.match(whyHeld('price moved too far from the earlier price'), /very different from the fund’s earlier one/);
  assert.match(whyHeld('price moved too far from the earlier price'), /saved the next time they are loaded/);
  assert.equal(whyHeld('something new'), 'something new');
});

test('replacing a saved price warns that it cannot always be restored', () => {
  const warning = acceptWarning('differs from the stored NAV', '48.1200', '84.1200');

  assert.match(warning, /48\.1200/);
  assert.match(warning, /84\.1200/);
  assert.match(warning, /may not be able to get the old price back/);
});

test('saving a price where none is saved replaces nothing', () => {
  const warning = acceptWarning('conflicting prices for this scheme and date', null, '84.1200');

  assert.doesNotMatch(warning, /old price/);
  assert.match(warning, /other prices held for this fund and date are rejected/);
});

test('rejecting says that waiting purchases stay waiting, where the date is left without a price', () => {
  for (const reason of [
    'wrong field count',
    'NAV is not a decimal of zero or more',
    'zero NAV after a real price',
    'price moved too far from the earlier price',
    'conflicting prices for this scheme and date',
  ]) {
    assert.match(rejectWarning(reason, readLine(LATEST), null), /purchases waiting .* stay waiting/, reason);
  }
});

test('rejecting says nothing of purchases where it cannot matter', () => {
  const line = readLine(LATEST);

  assert.doesNotMatch(rejectWarning('zero NAV after a real price', line, '48.1200'), /purchases/);
  assert.doesNotMatch(rejectWarning('differs from the stored NAV', line, '48.1200'), /purchases/);
  assert.doesNotMatch(rejectWarning('date is after today', line, null), /purchases/);
  assert.doesNotMatch(rejectWarning('date does not parse', readLine('1;;;;;;5;x'), null), /purchases/);
});

test('a confirmation stands only while what it says is unchanged', () => {
  assert.equal(confirmStands('replace 1 with 2', 'replace 1 with 2'), true);
  assert.equal(confirmStands('replace 1 with 2', 'replace 3 with 2'), false);
  // The stored price is being looked up again.
  assert.equal(confirmStands('replace 1 with 2', null), false);
  assert.equal(confirmStands(null, null), false);
});

test('a refusal for a row that has left the list is still shown', () => {
  const refusals = [
    { id: 1, title: 'A', message: 'The row is already decided' },
    { id: 2, title: 'B', message: 'The row is already accepted' },
  ];

  assert.deepEqual(goneRefusals(refusals, [row({ id: 2 })]), [refusals[0]]);
});

test('accepting the price already saved says that no price changes', () => {
  for (const [stored, arrived] of [
    ['84.1200', '84.1200'],
    ['84.12', '084.12000'],
    ['84', '84.000'],
  ]) {
    const warning = acceptWarning('differs from the stored NAV', stored, arrived);

    assert.match(warning, /No saved price changes/, arrived);
    assert.doesNotMatch(warning, /replaced|old price/, arrived);
  }
  assert.match(acceptWarning('differs from the stored NAV', '840', '84'), /replaced/);
  assert.match(acceptWarning('differs from the stored NAV', '84.00000000000000000001', '84'), /replaced/);
});

test('a price that cannot be read gets no rupee sign', () => {
  assert.equal(arrivedText('84.1200'), '\u20b9 84.1200');
  assert.equal(arrivedText('N.A.'), 'N.A.');
  assert.equal(arrivedText(''), 'Not readable');
  assert.equal(arrivedText(null), 'Not readable');
});
