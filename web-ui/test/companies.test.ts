import assert from 'node:assert/strict';
import { test } from 'node:test';
import type { Company } from '../src/api.ts';
import { companyBody, formValues, INDUSTRIES, removedCodes, STATUSES, type CompanyValues } from '../src/companies.ts';

const SAVED: Company = {
  id: 'c1',
  name: 'Sample Tools Ltd',
  industry: 'GENERAL',
  status: 'LISTED',
  symbol: 'SAMPLE',
  note: null,
  isins: [
    { isin: 'INE000000001', fromDate: null },
    { isin: 'INE000000002', fromDate: '2025-08-01' },
  ],
};

const row = (isin: string, fromDate = '') => ({ isin, fromDate, saved: false, removed: false });

const entered = (over: Partial<CompanyValues> = {}): CompanyValues => ({
  name: 'Sample Tools Ltd',
  industry: 'GENERAL',
  status: 'LISTED',
  symbol: '',
  note: '',
  isins: [row('INE000000001')],
  ...over,
});

test('the choices are worded in plain English', () => {
  assert.deepEqual(INDUSTRIES, {
    GENERAL: 'General business',
    BANK: 'Bank',
    NBFC: 'Lending company (not a bank)',
    INSURER: 'Insurer (stored, not scored)',
  });
  assert.deepEqual(STATUSES, { LISTED: 'Listed', SUSPENDED: 'Suspended', DELISTED: 'Delisted', MERGED: 'Merged' });
});

test('a new company starts empty, listed, with one share code to fill in', () => {
  assert.deepEqual(formValues(), entered({ name: '', isins: [row('')] }));
});

test('an edit that changes nothing sends every detail and the full list of share codes', () => {
  assert.deepEqual(companyBody(formValues(SAVED)), {
    body: {
      name: 'Sample Tools Ltd',
      industry: 'GENERAL',
      status: 'LISTED',
      symbol: 'SAMPLE',
      note: null,
      isins: [
        { isin: 'INE000000001', fromDate: null },
        { isin: 'INE000000002', fromDate: '2025-08-01' },
      ],
    },
  });
});

test('what was typed is tidied, and a blank new share code is left out', () => {
  const values = entered({ name: '  Sample Tools Ltd ', note: ' watch ', isins: [row(' ine000000001 '), row('')] });

  assert.deepEqual(companyBody(values).body, {
    name: 'Sample Tools Ltd',
    industry: 'GENERAL',
    status: 'LISTED',
    symbol: null,
    note: 'watch',
    isins: [{ isin: 'INE000000001', fromDate: null }],
  });
});

test('a removed share code is not sent, and is named until the change is saved', () => {
  const values = formValues(SAVED);
  values.isins[0].removed = true;

  assert.deepEqual((companyBody(values).body as { isins: unknown }).isins, [
    { isin: 'INE000000002', fromDate: '2025-08-01' },
  ]);
  assert.deepEqual(removedCodes(SAVED, values), ['INE000000001']);
});

test('typing over a saved share code counts as removing it', () => {
  const values = formValues(SAVED);
  values.isins[1].isin = 'INE000000003';

  assert.deepEqual(removedCodes(SAVED, values), ['INE000000002']);
});

test('nothing is removed from a company that is left as it was, or is new', () => {
  assert.deepEqual(removedCodes(SAVED, formValues(SAVED)), []);
  assert.deepEqual(removedCodes(undefined, entered()), []);
});

test('an entry the server would refuse is stopped with the reason', () => {
  const problem = (over: Partial<CompanyValues>) => companyBody(entered(over)).problem;

  assert.equal(problem({ name: '  ' }), 'Type the company name.');
  assert.equal(problem({ isins: [row('')] }), 'Give at least one share code.');
  assert.match(problem({ isins: [row('INE123')] })!, /^A share code is 12 characters/);
  assert.match(problem({ isins: [row('INE00000000A')] })!, /^A share code is 12 characters/);
  assert.equal(problem({ isins: [row('INE000000001'), row('ine000000001')] }), 'The share code INE000000001 is given twice.');
  assert.match(problem({ isins: [row('INE000000001'), row('', '2025-01-01')] })!, /is empty/);
});

test('a saved share code that is emptied is not dropped silently', () => {
  const values = formValues(SAVED);
  values.isins[0].isin = '';

  assert.match(companyBody(values).problem!, /is empty/);
});
