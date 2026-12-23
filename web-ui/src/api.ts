export interface Scheme {
  schemeCode: number;
  name: string;
  plan: string | null;
  option: string | null;
  isinGrowth: string | null;
}

/** The price stays a string, as the server sends it. */
export interface NavPoint {
  date: string;
  nav: string;
}

/** A row the engine would not save without the owner. The line is untrusted text from a file. */
export interface HeldRow {
  id: number;
  reason: string;
  fileSha256: string;
  lineNumber: number;
  rawLine: string;
  heldAt: string;
  resolution: 'ACCEPTED' | 'REJECTED' | null;
  acceptable: boolean;
}

/** Every decimal is a string, as the server sends it. A null has no value to give. */
export interface Figures {
  invested: string;
  withdrawn: string;
  value: string | null;
  gain: string | null;
  xirrPercent: string | null;
  shortPeriod: boolean;
  pending: string;
}

export interface FundSummary {
  schemeCode: number;
  units: string;
  navDate: string | null;
  figures: Figures;
}

export interface Summary {
  funds: FundSummary[];
  total: Figures;
}

export interface HistoryPoint {
  date: string;
  invested: string;
  value: string;
}

export interface Sip {
  id: string;
  schemeCode: number;
  amount: string;
  dayOfMonth: number;
  startDate: string;
  endDate: string | null;
}

export interface Transaction {
  id: string;
  sipId: string | null;
  dueDate: string | null;
  schemeCode: number;
  kind: 'BUY' | 'SELL';
  tradeDate: string;
  amount: string;
  status: 'PENDING' | 'ALLOTTED' | 'SKIPPED';
  units: string | null;
  unitsSource: 'ENTERED' | 'NAV' | null;
  nav: string | null;
  navDate: string | null;
}

export type FundGroup = 'EQUITY' | 'HYBRID' | 'DEBT' | 'INDEX_AND_OTHER';

export type Exclusion =
  | 'ETF'
  | 'NO_PLAN_OR_OPTION'
  | 'UNCLAIMED'
  | 'SHORT_HISTORY'
  | 'NOT_CURRENT'
  | 'INCOMPLETE'
  | 'PRICE_JUMP'
  | 'SMALL_CATEGORY';

/** Returns, worst fall and completeness are in percent. */
export interface RankedFund {
  position: number;
  schemeCode: number;
  name: string;
  category: string;
  categoryRank: number;
  categorySize: number;
  score: string;
  return5y: string;
  return3y: string;
  worstFall: string;
  completeness: string;
}

export interface Ranking {
  state: 'READY' | 'HISTORY_NOT_LOADED';
  asOf: string | null;
  categories: string[];
  excluded: Partial<Record<Exclusion, number>>;
  unclassified: number;
  funds: RankedFund[];
}

export type Industry = 'GENERAL' | 'BANK' | 'NBFC' | 'INSURER';

export type ListingStatus = 'LISTED' | 'SUSPENDED' | 'DELISTED' | 'MERGED';

export interface CompanyIsin {
  isin: string;
  /** The first date the company had this code, or null if not recorded. */
  fromDate: string | null;
}

export interface CompanyDraft {
  name: string;
  industry: Industry;
  status: ListingStatus;
  symbol: string | null;
  note: string | null;
  isins: CompanyIsin[];
}

export interface Company extends CompanyDraft {
  id: string;
}

/** The server said no to a change, and the message says why in words meant for the owner. */
export class Refused extends Error {}

/** Any other answer that is not a success. */
export class Failed extends Error {
  readonly status: number;

  constructor(status: number) {
    super(`Request failed with status ${status}`);
    this.status = status;
  }
}

export const HELD_LIMIT = 200;
export const COMPANY_LIMIT = 500;

const MARKET_DATA = '/api/v1/marketdata';
const PORTFOLIO = '/api/v1/portfolio';
const RESEARCH = '/api/v1/research';
const COMPANIES = '/api/v1/companies';
// A request that is not accepted, names nothing or does not fit the other entries.
const EXPLAINED = [400, 404, 409];

export function portfolioSummary(signal?: AbortSignal): Promise<Summary> {
  return send(`${PORTFOLIO}/summary`, { signal });
}

export function portfolioHistory(signal?: AbortSignal): Promise<HistoryPoint[]> {
  return send(`${PORTFOLIO}/history`, { signal });
}

export function sips(signal?: AbortSignal): Promise<Sip[]> {
  return send(`${PORTFOLIO}/sips`, { signal });
}

export function transactions(signal?: AbortSignal): Promise<Transaction[]> {
  return send(`${PORTFOLIO}/transactions`, { signal });
}

export function addSip(body: object): Promise<Sip> {
  return post(`${PORTFOLIO}/sips`, body);
}

export function updateSip(id: string, body: object): Promise<Sip> {
  return change('PUT', `${PORTFOLIO}/sips/${encodeURIComponent(id)}`, body);
}

export function addTransaction(body: object): Promise<Transaction> {
  return post(`${PORTFOLIO}/transactions`, body);
}

export function updateTransaction(id: string, body: object): Promise<Transaction> {
  return change('PUT', `${PORTFOLIO}/transactions/${encodeURIComponent(id)}`, body);
}

export function deleteTransaction(id: string): Promise<void> {
  return change('DELETE', `${PORTFOLIO}/transactions/${encodeURIComponent(id)}`);
}

export function companies(signal?: AbortSignal): Promise<Company[]> {
  return send(`${COMPANIES}?limit=${COMPANY_LIMIT}`, { signal });
}

export function addCompany(body: object): Promise<Company> {
  return post(COMPANIES, body);
}

export function updateCompany(id: string, body: object): Promise<Company> {
  return change('PUT', `${COMPANIES}/${encodeURIComponent(id)}`, body);
}

export function fundRankings(group: FundGroup, category: string, signal?: AbortSignal): Promise<Ranking> {
  const only = category === '' ? '' : `&category=${encodeURIComponent(category)}`;
  return send(`${RESEARCH}/fund-rankings?group=${group}${only}&limit=20`, { signal });
}

export function searchSchemes(text: string, signal?: AbortSignal): Promise<Scheme[]> {
  return send(`${MARKET_DATA}/schemes?q=${encodeURIComponent(text)}&limit=20`, { signal });
}

export function navSeries(schemeCode: number, signal?: AbortSignal): Promise<NavPoint[]> {
  return send(`${MARKET_DATA}/navs?scheme=${schemeCode}&from=1900-01-01&to=9999-12-31`, { signal });
}

export async function storedNav(schemeCode: number, date: string, signal?: AbortSignal): Promise<string | null> {
  const points = await send<NavPoint[]>(`${MARKET_DATA}/navs?scheme=${schemeCode}&from=${date}&to=${date}`, { signal });
  return points[0]?.nav ?? null;
}

export function heldRows(signal?: AbortSignal): Promise<HeldRow[]> {
  return send(`${MARKET_DATA}/navs/held?limit=${HELD_LIMIT}`, { signal });
}

export function decide(id: number, decision: 'accept' | 'reject'): Promise<void> {
  return post(`${MARKET_DATA}/navs/held/${id}/${decision}`);
}

export function post<T>(url: string, body?: unknown): Promise<T> {
  return change('POST', url, body);
}

/** Every change goes through here: the server refuses one without the token from its cookie. */
function change<T>(method: 'POST' | 'PUT' | 'DELETE', url: string, body?: unknown): Promise<T> {
  const headers: Record<string, string> = { 'X-XSRF-TOKEN': csrfToken() };
  if (body !== undefined) {
    headers['Content-Type'] = 'application/json';
  }
  return send(url, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) });
}

function csrfToken(): string {
  const cookie = document.cookie.split('; ').find((pair) => pair.startsWith('XSRF-TOKEN='));
  return cookie ? decodeURIComponent(cookie.slice('XSRF-TOKEN='.length)) : '';
}

async function send<T>(url: string, init: RequestInit): Promise<T> {
  const response = await fetch(url, init);
  if (EXPLAINED.includes(response.status)) {
    const problem = (await response.json().catch(() => null)) as { detail?: unknown } | null;
    if (typeof problem?.detail === 'string') {
      throw new Refused(problem.detail);
    }
  }
  if (!response.ok) {
    throw new Failed(response.status);
  }
  const text = await response.text();
  return (text === '' ? undefined : JSON.parse(text)) as T;
}
