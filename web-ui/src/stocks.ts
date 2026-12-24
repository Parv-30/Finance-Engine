import { INDUSTRIES } from './companies.ts';
import type { ActionKind, CompanyScore, CompanyWarning, Component, Rules, ScoreMetric, ScreenReason, Site, SiteVerdict } from './api.ts';
import type { Checked } from './portfolio.ts';

export const PARTS: Record<Component, string> = {
  QUALITY: 'Profit strength',
  GROWTH: 'Growth',
  RISK: 'Safety',
  VALUATION: 'Value for money',
};

export const COMPONENTS = Object.keys(PARTS) as Component[];

export const PART_HELP: Record<Component, string> = {
  QUALITY: 'Is it good at making money from the money put into it? Higher is better.',
  GROWTH: 'Are its sales (for a bank, its loans) and profit getting bigger? Looks at the last 3 years. Higher is better.',
  RISK: 'Can it handle its debts? For a bank: are people paying its loans back? Higher is safer.',
  VALUATION: 'Is the share cheap or costly for what the company earns and owns? Higher means cheaper.',
};

export const CAPITAL_NOTE =
  'Safety leaves out capital strength (the spare money kept to absorb losses), which is not known. ' +
  'It is worked out from bad loans alone.';
/** For list rows, where the whole explanation does not fit. */
export const CAPITAL_SHORT = 'Capital strength not included';
export const BAD_LOANS_NOTE = 'Bad loans figure is for the company alone, without its subsidiaries';

/** Each measure with the part it belongs to, its plain name and its unit. */
export const MEASURES: Record<ScoreMetric, { part: Component; name: string; unit: '%' | ' times' | '' }> = {
  ROE: { part: 'QUALITY', name: 'Yearly profit for every ₹100 of the owners’ money', unit: '%' },
  ROCE: { part: 'QUALITY', name: 'Yearly profit for every ₹100 used, borrowed money included', unit: '%' },
  ROA: { part: 'QUALITY', name: 'Yearly profit for every ₹100 the bank holds', unit: '%' },
  REVENUE_CAGR: { part: 'GROWTH', name: 'Sales growth a year, over 3 years', unit: '%' },
  PROFIT_CAGR: { part: 'GROWTH', name: 'Profit growth a year, over 3 years', unit: '%' },
  ADVANCES_CAGR: { part: 'GROWTH', name: 'Lending growth a year, over 3 years', unit: '%' },
  DEBT_TO_EQUITY: { part: 'RISK', name: 'Debt for every ₹1 of the owners’ money', unit: '' },
  INTEREST_COVER: { part: 'RISK', name: 'How many times profit can pay the yearly interest', unit: ' times' },
  NET_NPA: { part: 'RISK', name: 'Loans not being paid back', unit: '%' },
  CAPITAL_ADEQUACY: { part: 'RISK', name: 'Spare money kept to absorb losses', unit: '%' },
  PRICE_TO_EARNINGS: { part: 'VALUATION', name: 'Years of today’s profit you pay for', unit: '' },
  PRICE_TO_BOOK: { part: 'VALUATION', name: 'Price for every ₹1 the owners have in it', unit: '' },
};

export const metricText = (metric: ScoreMetric, value: string | null) =>
  value === null ? null : `${value}${MEASURES[metric].unit}`;

export const WARNINGS: Record<CompanyWarning, string> = {
  LOSS: 'The company made a loss in its latest year.',
  EQUITY_NOT_POSITIVE: 'It owes at least as much as it has: nothing is left for the owners.',
  HIGH_DEBT: 'Debt is more than twice the owners’ money.',
  LOW_INTEREST_COVER: 'Profit can pay the yearly interest less than 1.5 times.',
  REVENUE_DOWN: 'Sales fell compared with the year before.',
  PROFIT_WITHOUT_CASH: 'It shows a profit, but running the business used more cash than it brought in.',
  HIGH_NPA: 'More than ₹3 of every ₹100 lent is not being paid back.',
  STATEMENT_HELD: 'A company result is waiting for your decision.',
  POSSIBLE_MISSING_ACTION: 'The price jumped and no change to the shares is recorded. One may be missing.',
  STALE: 'The figures or the price are out of date.',
};

export function attention(score: CompanyScore): string[] {
  if (score.industry === 'INSURER') {
    return ['Insurers are not scored'];
  }
  const tags: string[] = [];
  if (score.warnings.includes('STATEMENT_HELD')) {
    tags.push('Result held');
  }
  if (score.staleFigures || score.stalePrice) {
    tags.push('Out of date');
  }
  const others = score.warnings.filter((warning) => warning !== 'STATEMENT_HELD' && warning !== 'STALE').length;
  if (others > 0) {
    tags.push(`${others} warning${others === 1 ? '' : 's'}`);
  }
  if (score.overall === null) {
    tags.push('Figure missing');
  }
  return tags;
}

export function reasonText({ kind, component, warning }: ScreenReason): string {
  switch (kind) {
    case 'INDUSTRY':
      return 'Not a kind of business you included';
    case 'MINIMUM_SCORE':
      return `${PARTS[component!]} is below your minimum`;
    case 'EXCLUDED_WARNING':
      return WARNINGS[warning!];
    case 'STALE_DATA':
      return WARNINGS.STALE;
    case 'INSURER':
      return 'Insurers are not scored';
    case 'SCORE_UNKNOWN':
      return `${PARTS[component!]} is not known`;
    case 'WARNING_UNKNOWN':
      return `Not enough figures to check this: ${WARNINGS[warning!]}`;
  }
}

/** Money items come first; the ones below are shown exactly as reported. */
export const ITEMS: Record<string, string> = {
  REVENUE: 'Sales',
  OTHER_INCOME: 'Other income',
  TOTAL_EXPENSES: 'All expenses',
  FINANCE_COSTS: 'of which interest on loans',
  DEPRECIATION: 'of which wear and tear',
  EXCEPTIONAL_ITEMS: 'One-off items',
  PROFIT_BEFORE_TAX: 'Profit before tax',
  TAX: 'Tax',
  OTHER_AFTER_TAX: 'Other amounts after tax',
  PROFIT_AFTER_TAX: 'Profit after tax',
  PROFIT_OWNERS: 'Profit that belongs to the owners',
  TOTAL_ASSETS: 'Everything the company has',
  EQUITY: 'Owners’ money',
  MINORITY_INTEREST: 'Others’ share in companies it owns',
  TOTAL_LIABILITIES: 'Everything it owes',
  BORROWINGS_LONG: 'Loans to repay after a year',
  BORROWINGS_SHORT: 'Loans to repay within a year',
  CASH: 'Cash',
  OPERATING_CASH_FLOW: 'Cash from running the business',
  ADVANCES: 'Loans given',
  INTEREST_EARNED: 'Interest earned',
  INTEREST_EXPENDED: 'Interest paid',
  EPS_BASIC: 'Profit for each share, ₹',
  EPS_DILUTED: 'Profit for each share if all promised shares are issued, ₹',
  SHARES_OUTSTANDING: 'Number of shares',
  FACE_VALUE: 'Face value of a share, ₹',
  GROSS_NPA_PERCENT: 'Loans not being paid back, before money set aside, %',
  NET_NPA_PERCENT: 'Loans not being paid back, %',
  CAPITAL_ADEQUACY_PERCENT: 'Spare money kept to absorb losses, %',
};

const UNSCALED = [
  'EPS_BASIC',
  'EPS_DILUTED',
  'SHARES_OUTSTANDING',
  'FACE_VALUE',
  'GROSS_NPA_PERCENT',
  'NET_NPA_PERCENT',
  'CAPITAL_ADEQUACY_PERCENT',
];

const CRORE_ZEROS = 7;

/** Indian grouping of the digits as text, so that none is rounded. */
function grouped(decimal: string): string {
  const [, sign, whole, fraction] = /^(-?)(\d+)(\.\d+)?$/.exec(decimal) ?? [];
  return whole === undefined ? decimal : sign + whole.replace(/\B(?=(\d\d)*\d{3}$)/g, ',') + (fraction ?? '');
}

/** Moves the decimal point left (or right, for a negative count) without arithmetic. */
function movePoint(value: string, places: number): string {
  const sign = value.startsWith('-') ? '-' : '';
  const [whole, fraction = ''] = value.slice(sign.length).split('.');
  const digits = '0'.repeat(Math.max(0, places)) + whole + fraction + '0'.repeat(Math.max(0, -places));
  const point = Math.max(0, places) + whole.length - places;
  const left = digits.slice(0, point).replace(/^0+(?=\d)/, '');
  const right = digits.slice(point).replace(/0+$/, '');
  return sign + left + (right ? `.${right}` : '');
}

/** Money in rupees crore; anything else, and money the site cannot convert, as reported. */
export function figureText(item: string, value: string, unitScale: string, currency: string): string {
  if (UNSCALED.includes(item)) {
    return grouped(value);
  }
  const scale = /^1(0*)$/.exec(unitScale);
  if (currency !== 'INR' || !scale) {
    return `${value} (${currency}, in units of ${unitScale})`;
  }
  return grouped(movePoint(value, CRORE_ZEROS - scale[1].length));
}

/** A failed check arrives with the engine's names for the figures. */
export function plainCheck(reason: string): string {
  if (reason === 'total_assets is not equity, minority interest and liabilities') {
    return 'Everything the company has is not owners’ money, others’ share and what it owes';
  }
  const plain = reason.replace(/\b[a-z]+(_[a-z]+)+\b|\b(revenue|tax|equity|cash|advances)\b/g, (word, _a, _b, at) => {
    const name = ITEMS[word.toUpperCase()];
    // "profit before tax" written out is left alone.
    return name && (word.includes('_') || at === 0) ? name : word;
  });
  return plain.charAt(0).toUpperCase() + plain.slice(1);
}

export interface RulesValues {
  general: boolean;
  banks: boolean;
  minimums: Record<Component, string>;
  excluded: CompanyWarning[];
  excludeStale: boolean;
}

export function rulesValues(rules?: Rules): RulesValues {
  const all = !rules || rules.industries.length === 0;
  return {
    general: all || rules.industries.includes('GENERAL'),
    banks: all || rules.industries.includes('BANK') || rules.industries.includes('NBFC'),
    minimums: { QUALITY: '', GROWTH: '', RISK: '', VALUATION: '', ...rules?.minimumScores },
    excluded: rules ? rules.excludedWarnings : ['STATEMENT_HELD', 'HIGH_DEBT'],
    excludeStale: rules?.excludeStale ?? true,
  };
}

export function rulesBody(values: RulesValues): Checked {
  if (!values.general && !values.banks) {
    return { problem: 'Include at least one kind of business.' };
  }
  const minimumScores: Partial<Record<Component, string>> = {};
  for (const part of COMPONENTS) {
    const text = values.minimums[part].trim();
    if (text === '') {
      continue;
    }
    if (!/^(100(\.0{1,4})?|\d{1,2}(\.\d{1,4})?)$/.test(text)) {
      return { problem: 'A minimum score is a number from 0 to 100.' };
    }
    minimumScores[part] = text;
  }
  const industries = [...(values.general ? ['GENERAL'] : []), ...(values.banks ? ['BANK', 'NBFC'] : [])];
  return {
    body: { industries, minimumScores, excludedWarnings: values.excluded, excludeStale: values.excludeStale },
  };
}

/** The rules in words, for a saved result. */
export function rulesText({ industries, minimumScores, excludedWarnings, excludeStale }: Rules): string[] {
  const included = industries.map((industry) => INDUSTRIES[industry]).join(', ');
  const minimums = COMPONENTS.filter((part) => minimumScores[part] !== undefined).map(
    (part) => `${PARTS[part]} at least ${minimumScores[part]}`,
  );
  const excluded = excludedWarnings.map((warning) => WARNINGS[warning]).join(' ');
  return [
    `Included: ${included || 'every kind of business'}`,
    `Minimum scores: ${minimums.join(', ') || 'none'}`,
    `Left out companies with these warnings: ${excluded || 'none'}`,
    `Companies with out-of-date figures or price: ${excludeStale ? 'left out' : 'kept'}`,
  ];
}

export const VERDICTS: Record<SiteVerdict, string> = {
  ALLOWED: 'The terms allow it',
  UNCLEAR: 'The terms are silent or unclear',
  FORBIDDEN: 'The terms forbid it',
};

export interface SiteValues {
  listingUrl: string;
  hosts: string;
  termsUrl: string;
  termsReadOn: string;
  termsNote: string;
  verdict: SiteVerdict | null;
  acceptRisk: boolean;
  riskAcceptedOn: string | null;
}

export function siteValues(site?: Site | null): SiteValues {
  return {
    listingUrl: site?.listingUrl ?? '',
    hosts: site?.documentHosts.join(', ') ?? '',
    termsUrl: site?.termsUrl ?? '',
    termsReadOn: site?.termsReadOn ?? '',
    termsNote: site?.termsNote ?? '',
    verdict: site?.verdict ?? null,
    acceptRisk: Boolean(site?.riskAcceptedOn),
    riskAcceptedOn: site?.riskAcceptedOn ?? null,
  };
}

/** A risk can be accepted only for unclear terms. */
export function withVerdict(values: SiteValues, verdict: SiteVerdict): SiteValues {
  return { ...values, verdict, acceptRisk: verdict === 'UNCLEAR' && values.acceptRisk };
}

export function siteBody(values: SiteValues, today: string, reactivate: boolean): Checked {
  if (values.listingUrl.trim() === '') {
    return { problem: 'Type the investor page address.' };
  }
  return {
    body: {
      listingUrl: values.listingUrl.trim(),
      documentHosts: values.hosts.split(/[\s,]+/).filter(Boolean),
      termsUrl: values.termsUrl.trim() || null,
      termsReadOn: values.termsReadOn || null,
      termsNote: values.termsNote.trim() || null,
      verdict: values.verdict,
      riskAcceptedOn: values.acceptRisk ? (values.riskAcceptedOn ?? today) : null,
      reactivate,
    },
  };
}

/** Only decides what the button looks like: the server is what refuses. */
export function canCollect(site: Site | null): boolean {
  return (
    site !== null &&
    site.state === 'ACTIVE' &&
    (site.verdict === 'ALLOWED' || (site.verdict === 'UNCLEAR' && site.riskAcceptedOn !== null))
  );
}

export const ACTIONS: Record<ActionKind, string> = {
  SPLIT: 'Each share split into smaller ones',
  BONUS: 'Free extra shares',
  RIGHTS: 'New shares offered to holders',
  MERGER: 'Merger',
  DEMERGER: 'Part of the business split off',
  DIVIDEND: 'Dividend (recorded, prices not changed)',
};

export const needsRatio = (kind: ActionKind) => kind === 'SPLIT' || kind === 'BONUS';
export const takesFactor = (kind: ActionKind) => kind === 'RIGHTS' || kind === 'MERGER' || kind === 'DEMERGER';

export interface ActionValues {
  isin: string;
  exDate: string;
  kind: ActionKind;
  ratioFrom: string;
  ratioTo: string;
  factor: string;
  newIsin: string;
  sourceUrl: string;
}

export function actionBody(values: ActionValues): Checked {
  if (values.exDate === '') {
    return { problem: 'Give the date it took effect.' };
  }
  if (values.sourceUrl.trim() === '') {
    return { problem: 'Type the source web address: it is required.' };
  }
  const ratio = needsRatio(values.kind);
  return {
    body: {
      isin: values.isin,
      exDate: values.exDate,
      kind: values.kind,
      ratioFrom: ratio ? values.ratioFrom.trim() || null : null,
      ratioTo: ratio ? values.ratioTo.trim() || null : null,
      factor: takesFactor(values.kind) ? values.factor.trim() || null : null,
      newIsin: values.newIsin.trim().toUpperCase() || null,
      sourceUrl: values.sourceUrl.trim(),
    },
  };
}

export function waitingCount(lists: { open: number; full: boolean }[]): string | null {
  const open = lists.reduce((total, list) => total + list.open, 0);
  if (open === 0) {
    return null;
  }
  return lists.some((list) => list.full) ? `${open}+` : String(open);
}
