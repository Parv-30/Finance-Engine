import type { Exclusion, FundGroup } from './api.ts';

// The words of the Top funds page. Every figure on it comes from the server.

export const GROUPS: { id: FundGroup; name: string; about: string }[] = [
  { id: 'EQUITY', name: 'Equity', about: 'Funds that mainly buy shares of companies.' },
  { id: 'HYBRID', name: 'Hybrid', about: 'Funds that mix shares with loans to governments and companies.' },
  { id: 'DEBT', name: 'Debt', about: 'Funds that mainly lend to governments and companies and earn interest.' },
  {
    id: 'INDEX_AND_OTHER',
    name: 'Index and other',
    about:
      'Index funds, funds that buy other funds, and retirement and children\u2019s funds. These are very unlike each ' +
      'other (a broad market index, one sector, gold, overseas), so compare within a category.',
  },
];

export const MEASURES = [
  {
    name: 'Group place',
    help: 'Where the fund stands among the funds of this group, by score. It does not mean a higher return than the fund below.',
  },
  {
    name: 'Rank in category',
    help: 'Where the fund stands among funds of its own kind. "2 of 9" means second best score of nine.',
  },
  {
    name: 'Score',
    help:
      'From 0 to 100: how the fund did against others of its own category only. The 5-year return counts for 40%, ' +
      'the 3-year return for 30% and a small worst fall for 30%. A high score is not a sign of safety.',
  },
  {
    name: '5-year return',
    help: 'How much the fund\u2019s price grew per year, on average, over the last 5 years. It did not grow by this much every year.',
  },
  { name: '3-year return', help: 'The same yearly average, over the last 3 years.' },
  {
    name: 'Worst fall',
    help: 'The biggest drop from a high point to a later low point in the last 5 years. Smaller means a calmer ride so far.',
  },
  {
    name: 'Completeness',
    help: 'The share of expected price dates for which this fund has a price. Below 95% a fund is not ranked.',
  },
];

export const LIMITS = [
  'Past returns do not predict future returns.',
  'Funds that were merged or closed have dropped out, so the funds still here look better than all of them did.',
  'Five years that start in late 2021 do not include the market crash of 2020.',
  'Categories carry very different risk. A high score in a small-cap or sector category does not mean the fund is safe. ' +
    '"Index and other" mixes unlike things: broad index, sector index, gold and overseas.',
  'Costs beyond those already in the fund\u2019s price, tax, exit load (a charge for leaving early) and whether a fund ' +
    'suits your goals are not considered. Categories are today\u2019s, not those of five years ago.',
  'This is not investment advice. You make your own decisions.',
];

// In the order of the server's list of reasons.
const REASONS: Record<Exclusion, string> = {
  ETF: 'Exchange traded funds (bought like shares), which this list does not cover',
  NO_PLAN_OR_OPTION: 'The price file does not say which plan or option it is, so some good funds may be missing',
  UNCLAIMED: 'Holds money that investors have not claimed; not a fund to buy',
  SHORT_HISTORY: 'Less than 5 years of history',
  NOT_CURRENT: 'No recent price (closed or merged)',
  INCOMPLETE: 'Too many prices missing',
  PRICE_JUMP: 'Price changed by more than 25% at once, more likely a unit split or a data fault than the market',
  SMALL_CATEGORY: 'Category has fewer than 5 funds left to compare',
};
const UNCLASSIFIED = 'Category not recognised, so in no group';

export function leftOut(excluded: Partial<Record<Exclusion, number>>, unclassified: number) {
  const counts: Record<string, number> = excluded;
  // A reason added by a newer server is listed under its own code rather than dropped.
  const codes = [...new Set([...Object.keys(REASONS), ...Object.keys(counts)])];
  const rows = codes.map((code) => ({
    reason: (REASONS as Record<string, string>)[code] ?? code,
    count: counts[code] ?? 0,
  }));
  return [...rows, { reason: UNCLASSIFIED, count: unclassified }].filter((row) => row.count > 0);
}
