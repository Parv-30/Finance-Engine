import type { Company, CompanyDraft, Industry, ListingStatus } from './api.ts';
import type { Checked } from './portfolio.ts';

export const INDUSTRIES: Record<Industry, string> = {
  GENERAL: 'General business',
  BANK: 'Bank',
  NBFC: 'Lending company (not a bank)',
  INSURER: 'Insurer (stored, not scored)',
};

export const STATUSES: Record<ListingStatus, string> = {
  LISTED: 'Listed',
  SUSPENDED: 'Suspended',
  DELISTED: 'Delisted',
  MERGED: 'Merged',
};

export interface IsinRow {
  isin: string;
  /** Empty if not recorded. */
  fromDate: string;
  saved: boolean;
  removed: boolean;
}

export interface CompanyValues {
  name: string;
  industry: Industry;
  status: ListingStatus;
  symbol: string;
  note: string;
  isins: IsinRow[];
}

const ISIN = /^[A-Z]{2}[A-Z0-9]{9}[0-9]$/;

export const newIsinRow = (): IsinRow => ({ isin: '', fromDate: '', saved: false, removed: false });

export function formValues(company?: Company): CompanyValues {
  return {
    name: company?.name ?? '',
    industry: company?.industry ?? 'GENERAL',
    status: company?.status ?? 'LISTED',
    symbol: company?.symbol ?? '',
    note: company?.note ?? '',
    isins: company
      ? company.isins.map(({ isin, fromDate }) => ({ isin, fromDate: fromDate ?? '', saved: true, removed: false }))
      : [newIsinRow()],
  };
}

const tidyIsin = (isin: string) => isin.trim().toUpperCase();

/** A new row with nothing in it was added and not used. An emptied saved row is not dropped silently. */
const kept = (values: CompanyValues) =>
  values.isins.filter((row) => !row.removed && (row.saved || tidyIsin(row.isin) !== '' || row.fromDate !== ''));

/** The server replaces the whole list, so a saved code that is not sent is lost. */
export function removedCodes(company: Company | undefined, values: CompanyValues): string[] {
  const sent = new Set(kept(values).map((row) => tidyIsin(row.isin)));
  return (company?.isins ?? []).map((entry) => entry.isin).filter((isin) => !sent.has(isin));
}

export function companyBody(values: CompanyValues): Checked {
  const name = values.name.trim();
  if (name === '') {
    return { problem: 'Type the company name.' };
  }
  const isins = kept(values).map((row) => ({ isin: tidyIsin(row.isin), fromDate: row.fromDate || null }));
  const problem = isinProblem(isins.map((entry) => entry.isin));
  if (problem) {
    return { problem };
  }
  const body = {
    name,
    industry: values.industry,
    status: values.status,
    symbol: values.symbol.trim() || null,
    note: values.note.trim() || null,
    isins,
  } satisfies CompanyDraft;
  return { body };
}

function isinProblem(codes: string[]): string | null {
  if (codes.length === 0) {
    return 'Give at least one share code.';
  }
  if (codes.includes('')) {
    return 'A share code is empty. Type it, or use Remove.';
  }
  if (!codes.every((code) => ISIN.test(code))) {
    return 'A share code is 12 characters: two letters, nine letters or digits, then a digit.';
  }
  const twice = codes.find((code, index) => codes.indexOf(code) !== index);
  return twice ? `The share code ${twice} is given twice.` : null;
}
