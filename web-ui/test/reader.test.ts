import assert from 'node:assert/strict';
import { test } from 'node:test';
import {
  figureRows,
  outcome,
  pageImageAddress,
  plainEvidence,
  plainReason,
  plainRefusal,
  readBody,
  reasonsOf,
} from '../src/reader.ts';

const line = (over: object) => ({
  item: 'REVENUE',
  section: 'PROFIT_AND_LOSS',
  page: 41,
  text: 'Revenue from operations 886.40 798.60',
  currentToken: '886.40',
  previousToken: '798.60',
  value: '886.40',
  unitScale: '10000000',
  problem: null,
  ...over,
});

test('a read request keeps the pages only if they were typed', () => {
  const values = { periodEnd: '2026-03-31', basis: 'CONSOLIDATED' as const, balanceSheet: '', profitAndLoss: '' };
  assert.deepEqual(readBody(values), { body: { periodEnd: '2026-03-31', basis: 'CONSOLIDATED', pages: null } });
  assert.deepEqual(readBody({ ...values, profitAndLoss: '42-43, 50' }), {
    body: { periodEnd: '2026-03-31', basis: 'CONSOLIDATED', pages: { profitAndLoss: [42, 43, 50] } },
  });
  assert.ok(readBody({ ...values, periodEnd: '' }).problem);
  for (const wrong of ['0', '1001', '9-7', 'ten', '1-11', '1-999999999']) {
    assert.ok(readBody({ ...values, balanceSheet: wrong }).problem, wrong);
  }
});

test('the reasons a reading waits are in plain words, each once', () => {
  assert.equal(plainReason('cash has no second witness'), 'Nothing else confirms “Cash”.');
  assert.equal(plainReason('the previous year column of revenue is not confirmed'), 'Nothing confirms last year’s column for “Sales”.');
  assert.equal(plainReason('tax differs from another reading'), '“Tax” differs from another reading.');
  assert.match(plainReason('read from a PDF by code: held until the owner decides'), /you decide/);
  assert.equal(plainReason('total_assets is missing'), 'Everything the company has is missing.');
  assert.deepEqual(reasonsOf(['a', 'b'], ['b', 'c']), ['a', 'b', 'c']);
});

test('the evidence of an automatic acceptance is in plain words, without internal numbers', () => {
  assert.equal(plainEvidence('cash: in a sum that holds'), 'Cash: inside a sum that adds up.');
  assert.equal(plainEvidence('cash: in a section sum that holds'), 'Cash: inside a sum that adds up.');
  assert.equal(plainEvidence('revenue previous year: agrees with statement 1b2c'), 'Sales, year before: agrees with figures already stored.');
  assert.equal(plainEvidence('cash: equals the reading 1b of document 2c'), 'Cash: the same in another document.');
  assert.equal(plainEvidence('reader version 3'), 'Reader version 3.');
});

test('a refused sheet says why and what to do', () => {
  assert.match(plainRefusal('The reading has a doubt that is not about single figures: type the sheet from the pages'), /whole reading.*[Tt]ype/);
  assert.match(plainRefusal('A statement of this year is rejected: type the sheet from the pages'), /You rejected.*[Tt]ype/);
  assert.match(plainRefusal('The read has no figure to put in a sheet'), /Every figure.*[Tt]ype/);
  assert.match(plainRefusal('Only a reading that made a statement has a sheet'), /no sheet/);
  assert.equal(plainRefusal('Something else'), 'Something else');
});

test('a figure is listed once, with its printed lines and only its own doubts', () => {
  const rows = figureRows(
    [
      line({ item: 'EQUITY', section: 'BALANCE_SHEET', page: 40, text: 'Capital', value: '10' }),
      line({ item: 'EQUITY', section: 'BALANCE_SHEET', page: 40, text: 'Reserves', value: '10' }),
      line({ item: 'CASH', value: null, problem: 'the two readings differ' }),
    ] as any,
    ['equity has no second witness', 'total_assets is missing'],
  );

  assert.deepEqual(rows.map((row) => [row.item, row.value, row.pages]), [['EQUITY', '10', [40]], ['CASH', null, [41]]]);
  assert.deepEqual(rows[0].doubts, ['Nothing else confirms “Owners’ money”.']);
  assert.deepEqual(rows[1].doubts, ['The two readings differ.']);
});

test('what became of a reading', () => {
  const read = { status: 'HELD', statementId: 's' } as any;
  assert.equal(outcome(undefined, []).text, 'Not read yet');
  assert.equal(outcome(read, [{ id: 's', status: 'HELD', acceptedBy: null }] as any).text, 'Waiting for you');
  assert.equal(outcome(read, [{ id: 's', status: 'ACCEPTED', acceptedBy: 'CHECKS' }] as any).text, 'Accepted by checks');
  assert.equal(outcome(read, [{ id: 's', status: 'ACCEPTED', acceptedBy: 'OWNER' }] as any).text, 'Accepted by you');
  assert.equal(outcome(read, [{ id: 's', status: 'REJECTED', acceptedBy: 'CHECKS' }] as any).text, 'Rejected');
  assert.equal(outcome({ status: 'NOTHING' } as any, []).text, 'Nothing read');
  assert.equal(outcome({ status: 'QUEUED' } as any, []).text, 'Reading now');
});

test('a page picture is asked from the application', () => {
  assert.equal(pageImageAddress('a b', 3), '/api/v1/documents/a%20b/pages/3/image');
});
