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
  /** Why there is no yearly return; null when there is one. */
  xirrReason: 'NO_PRICE' | 'NOTHING_COUNTED' | 'ONE_WAY' | 'SAME_DAY' | 'NO_COMMON_DATE' | 'TRADE_AFTER_COMMON_DATE' | 'TOO_HIGH' | 'TOO_LOW' | 'NO_ANSWER' | 'SEVERAL_ANSWERS' | null;
}

export interface FundSummary {
  schemeCode: number;
  units: string;
  navDate: string | null;
  figures: Figures;
  /** Sells of more units than the fund held on their date. */
  shortSells: string[];
}

/** SIP payments counted as invested that have no answer yet. */
export interface Unconfirmed {
  count: number;
  amount: string;
  ids: string[];
}

export interface Summary {
  funds: FundSummary[];
  total: Figures;
  unconfirmed: Unconfirmed;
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
  payment: 'CONFIRMED' | 'FAILED' | null;
}

export interface EntryChange {
  at: string;
  action: 'CREATED' | 'CHANGED' | 'DELETED';
  /** True for what the application did itself. */
  automatic: boolean;
  before: Record<string, string | null> | null;
  after: Record<string, string | null> | null;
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
  volatility: string | null;
  lowestYearReturn: string | null;
  middleYearReturn: string | null;
  recoveryDays: number | null;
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

export type Basis = 'STANDALONE' | 'CONSOLIDATED';
export type Component = 'QUALITY' | 'GROWTH' | 'RISK' | 'VALUATION';
export type CompanyWarning =
  | 'LOSS'
  | 'EQUITY_NOT_POSITIVE'
  | 'HIGH_DEBT'
  | 'LOW_INTEREST_COVER'
  | 'REVENUE_DOWN'
  | 'PROFIT_WITHOUT_CASH'
  | 'HIGH_NPA'
  | 'STATEMENT_HELD'
  | 'POSSIBLE_MISSING_ACTION'
  | 'STALE';
export type ScoreMetric =
  | 'ROE'
  | 'ROCE'
  | 'ROA'
  | 'REVENUE_CAGR'
  | 'PROFIT_CAGR'
  | 'ADVANCES_CAGR'
  | 'DEBT_TO_EQUITY'
  | 'INTEREST_COVER'
  | 'NET_NPA'
  | 'CAPITAL_ADEQUACY'
  | 'PRICE_TO_EARNINGS'
  | 'PRICE_TO_BOOK';

export interface CompanyScore {
  industry: Industry;
  basis: Basis | null;
  periodEnd: string | null;
  statementIds: string[];
  price: { date: string; close: string } | null;
  metrics: { metric: ScoreMetric; value: string | null; score: string | null }[];
  /** Null is unknown. */
  components: Record<Component, string | null>;
  overall: string | null;
  knownMetrics: number;
  totalMetrics: number;
  warnings: CompanyWarning[];
  staleFigures: boolean;
  stalePrice: boolean;
  capitalNotIncluded: boolean;
  badLoansCompanyAlone: boolean;
  /** The standalone statement that gave the bad-loan ratio; not one of statementIds. */
  badLoansStatementId: string | null;
}

export interface Rules {
  industries: Industry[];
  minimumScores: Partial<Record<Component, string>>;
  excludedWarnings: CompanyWarning[];
  excludeStale: boolean;
}

export interface ScreenReason {
  kind: 'INDUSTRY' | 'MINIMUM_SCORE' | 'EXCLUDED_WARNING' | 'STALE_DATA' | 'INSURER' | 'SCORE_UNKNOWN' | 'WARNING_UNKNOWN';
  component: Component | null;
  warning: CompanyWarning | null;
}

export interface ScreenEntry {
  companyId: string;
  companyName: string;
  reasons: ScreenReason[];
  score: CompanyScore;
}

export interface Screen {
  asOf: string;
  scorecardVersion: string;
  rules: Rules;
  passed: ScreenEntry[];
  failed: ScreenEntry[];
  notJudged: ScreenEntry[];
}

export interface RuleSet {
  id: string;
  name: string;
  rules: Rules;
  createdAt: string;
}

export interface ShortlistSummary {
  id: string;
  name: string;
  asOf: string;
  scorecardVersion: string;
  createdAt: string;
}

export interface Shortlist {
  id: string;
  name: string;
  createdAt: string;
  result: Screen;
}

export interface Statement {
  id: string;
  companyId: string;
  periodEnd: string;
  months: number;
  basis: Basis;
  revision: number;
  audited: boolean | null;
  currency: string;
  unitScale: string;
  documentId: string;
  origin: 'XBRL' | 'SHEET' | 'PDF';
  publishedOn: string | null;
  recordedAt: string;
  status: 'ACCEPTED' | 'HELD' | 'REJECTED';
  holdReasons: string[];
  decisionNote: string | null;
  figures: { item: string; value: string; page: number | null; tag: string | null; context: string | null }[];
  /** Null if it was accepted on import or never accepted. */
  acceptedBy: 'OWNER' | 'CHECKS' | null;
  evidence: string[];
}

export interface Pages {
  balanceSheet?: number[];
  profitAndLoss?: number[];
}

export interface ReadRequest {
  periodEnd: string;
  basis: Basis;
  pages: Pages | null;
}

export interface Read {
  id: string;
  documentId: string;
  periodEnd: string;
  basis: Basis;
  pages: Pages | null;
  status: 'QUEUED' | 'READ' | 'HELD' | 'COMPARED' | 'UNCHANGED' | 'NOTHING' | 'FAILED';
  problems: string[];
  readerVersion: string;
  runId: string;
  createdAt: string;
  statementId: string | null;
}

/** A printed line. The text and tokens are the file's own, so untrusted. */
export interface ReadLine {
  item: string | null;
  section: 'BALANCE_SHEET' | 'PROFIT_AND_LOSS';
  page: number;
  text: string;
  currentToken: string | null;
  previousToken: string | null;
  value: string | null;
  unitScale: string | null;
  problem: string | null;
}

export interface ReadDetail {
  read: Read;
  lines: ReadLine[];
  unmatched: ReadLine[];
}

export type DocumentKind = 'UNKNOWN' | 'ANNUAL_REPORT' | 'FINANCIAL_RESULTS' | 'OTHER';

export interface CompanyDocument {
  id: string;
  companyId: string;
  sha256: string | null;
  source: 'SITE' | 'INBOX';
  url: string | null;
  originalName: string;
  kind: DocumentKind;
  status: 'LISTED' | 'STORED';
  publishedOn: string | null;
  firstSeenAt: string;
  storedAt: string | null;
  problem: string | null;
}

export type SiteVerdict = 'ALLOWED' | 'UNCLEAR' | 'FORBIDDEN';

export interface Site {
  companyId: string;
  listingUrl: string;
  documentHosts: string[];
  termsUrl: string | null;
  termsReadOn: string | null;
  termsNote: string | null;
  verdict: SiteVerdict | null;
  riskAcceptedOn: string | null;
  state: 'ACTIVE' | 'BLOCKED';
  blockedReason: string | null;
}

export interface InboxScan {
  added: number;
  alreadyStored: number;
  refused: { file: string; reason: string }[];
}

export interface SheetImport {
  added: number;
  unchanged: number;
  held: number;
  rejected: { file: string; problems: string[] }[];
}

export interface PriceImport {
  files: { fileName: string; stored: number; unchanged: number; held: number; rejected: string | null }[];
}

export interface PriceSeries {
  points: { date: string; close: string; adjustedClose: string | null }[];
  breakDates: string[];
  suspectDates: string[];
}

export interface HeldPrice {
  id: number;
  reason: string;
  fileSha256: string;
  fileName: string;
  lineNumber: number;
  rawLine: string;
  heldAt: string;
  resolution: 'ACCEPTED' | 'REJECTED' | null;
  acceptable: boolean;
}

export type ActionKind = 'SPLIT' | 'BONUS' | 'RIGHTS' | 'MERGER' | 'DEMERGER' | 'DIVIDEND';

export interface CorporateAction {
  id: number;
  isin: string;
  exDate: string;
  kind: ActionKind;
  ratioFrom: string | null;
  ratioTo: string | null;
  newIsin: string | null;
  factor: string | null;
  sourceUrl: string;
  recordedAt: string;
  cancelledAt: string | null;
}

export interface AnalysisState {
  configured: boolean;
  model: string | null;
  callsToday: number;
  dailyLimit: number;
  /** Null when not paused. */
  pausedUntil: string | null;
}

/** All that a request for an explanation would send. */
export interface ExplanationPreview {
  instructions: string;
  text: string;
  contentHash: string;
}

/** The text is written by AI: shown as plain text only. */
export interface Explanation {
  asOf: string;
  text: string;
  model: string;
  createdAt: string;
  outOfDate: boolean;
}

/** All the report text that a request for risk notes would send. */
export interface NotesPreview {
  documentId: string;
  pages: number[];
  instructions: string;
  text: string;
  contentHash: string;
  siteVerdict: SiteVerdict | null;
  termsNote: string | null;
}

/** The topic and summary are written by AI: shown as plain text only. */
export interface ReportNote {
  id: string;
  documentId: string;
  topic: string;
  quote: string;
  page: number;
  summary: string;
  model: string;
  promptVersion: string;
  createdAt: string;
  /** Notes of the same request that failed the checks and were not kept. */
  dropped?: number;
}

/** ACT needs the owner to do something; KNOW is only to be read. */
export interface Alert {
  kind: string;
  severity: 'ACT' | 'KNOW';
  title: string;
  whatToDo: string;
  href: string;
  asOf: string | null;
}

export type RunStatus = 'RUNNING' | 'SUCCEEDED' | 'FAILED';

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
export const READ_LIMIT = 500;
export const COMPANY_LIMIT = 500;
export const STATEMENT_LIMIT = 500;
export const HELD_PRICE_LIMIT = 200;
export const SHORTLIST_LIMIT = 100;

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

/** The key is one for each filled-in form: the server adds nothing twice under one key. */
export function addSip(body: object, key: string): Promise<Sip> {
  return change('POST', `${PORTFOLIO}/sips`, body, { 'Idempotency-Key': key });
}

export function updateSip(id: string, body: object): Promise<Sip> {
  return change('PUT', `${PORTFOLIO}/sips/${encodeURIComponent(id)}`, body);
}

export function addTransaction(body: object, key: string): Promise<Transaction> {
  return change('POST', `${PORTFOLIO}/transactions`, body, { 'Idempotency-Key': key });
}

export function entryChanges(id: string, signal?: AbortSignal): Promise<EntryChange[]> {
  return send(`${PORTFOLIO}/entries/${encodeURIComponent(id)}/changes`, { signal });
}

export function updateTransaction(id: string, body: object): Promise<Transaction> {
  return change('PUT', `${PORTFOLIO}/transactions/${encodeURIComponent(id)}`, body);
}

export function confirmPayments(ids: string[]): Promise<void> {
  return post(`${PORTFOLIO}/transactions/confirm`, { ids });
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

const one = (base: string, id: string) => `${base}/${encodeURIComponent(id)}`;
const FILINGS = '/api/v1/filings';
const STATEMENTS = '/api/v1/statements';
const DOCUMENTS = '/api/v1/documents';
const PRICES = '/api/v1/prices';

export function companyScore(id: string, asOf: string, signal?: AbortSignal): Promise<CompanyScore> {
  return send(`${one(COMPANIES, id)}/score?asOf=${asOf}`, { signal });
}

export function companyStatements(id: string, signal?: AbortSignal): Promise<Statement[]> {
  return send(`${one(COMPANIES, id)}/statements?limit=${STATEMENT_LIMIT}`, { signal });
}

export function companyDocuments(id: string, signal?: AbortSignal): Promise<CompanyDocument[]> {
  return send(`${one(COMPANIES, id)}/documents?limit=500`, { signal });
}

export const documentAddress = (id: string) => `${one(DOCUMENTS, id)}/content`;

export function updateDocument(id: string, body: object): Promise<CompanyDocument> {
  return change('PUT', one(DOCUMENTS, id), body);
}

export function readXbrl(id: string): Promise<Statement[]> {
  return post(`${one(DOCUMENTS, id)}/read-xbrl`);
}

export async function companySite(id: string, signal?: AbortSignal): Promise<Site | null> {
  try {
    return await send<Site>(`${one(COMPANIES, id)}/site`, { signal });
  } catch (error) {
    // Only a company already on screen is asked about, so "not found" means it has no entry.
    if (error instanceof Refused) {
      return null;
    }
    throw error;
  }
}

export function saveSite(id: string, body: object): Promise<Site> {
  return change('PUT', `${one(COMPANIES, id)}/site`, body);
}

export function collectDocuments(id: string): Promise<{ runId: string }> {
  return post(`${one(COMPANIES, id)}/site/collect`);
}

export function scanInbox(): Promise<InboxScan> {
  return post(`${FILINGS}/inbox-scan`);
}

export function importSheets(): Promise<SheetImport> {
  return post(`${FILINGS}/sheets-import`);
}

export function importPrices(): Promise<PriceImport> {
  return post(`${PRICES}/import`);
}

export function companyPrices(id: string, to: string, signal?: AbortSignal): Promise<PriceSeries> {
  return send(`${one(COMPANIES, id)}/prices?from=1900-01-01&to=${to}`, { signal });
}

export function heldStatements(signal?: AbortSignal): Promise<Statement[]> {
  return send(`${STATEMENTS}/held?limit=${STATEMENT_LIMIT}`, { signal });
}

export function acceptStatement(id: string, note: string): Promise<Statement> {
  return post(`${one(STATEMENTS, id)}/accept`, { note });
}

export function rejectStatement(id: string, note: string | null): Promise<Statement> {
  return post(`${one(STATEMENTS, id)}/reject`, { note });
}

export function startRead(documentId: string, body: ReadRequest): Promise<{ readId: string; runId: string }> {
  return post(`${one(DOCUMENTS, documentId)}/reads`, body);
}

export interface AccuracyCounts {
  correct: number;
  wrong: number;
  missing: number;
  total: number;
}

export interface WrongFigure {
  companyId: string;
  company: string;
  periodEnd: string;
  basis: Basis;
  item: string;
  read: string;
  readUnitScale: string;
  xbrl: string;
  xbrlUnitScale: string;
  documentId: string;
  page: number;
  byChecks: boolean;
}

export interface AccuracyVersion {
  readerVersion: string;
  statements: number;
  statementsAccepted: number;
  figures: number;
  figuresAccepted: number;
  figuresJudged: number;
  uncheckedAccepted: number;
  filesNotRead: number;
  reading: AccuracyCounts;
  companies: { companyId: string; name: string; reading: AccuracyCounts }[];
  items: { item: string; reading: AccuracyCounts }[];
  wrongAccepted: WrongFigure[];
}

export interface AccuracyReport {
  currentVersion: string;
  switchedOnVersion: string;
  filesNotRead: number;
  yearsHeldXbrl: number;
  versions: AccuracyVersion[];
}

export function accuracyReport(signal?: AbortSignal): Promise<AccuracyReport> {
  return send(`${FILINGS}/accuracy`, { signal });
}

export function pdfReads(signal?: AbortSignal): Promise<Read[]> {
  return send(`${FILINGS}/reads?limit=${READ_LIMIT}`, { signal });
}

export function pdfRead(id: string, signal?: AbortSignal): Promise<ReadDetail> {
  return send(one(`${FILINGS}/reads`, id), { signal });
}

/** A file rather than JSON, and fetched so that a refusal can be shown instead of saved. */
export async function readingSheet(id: string): Promise<Blob> {
  const response = await answered(`${one(`${FILINGS}/reads`, id)}/sheet`, {});
  return response.blob();
}

export function heldPrices(signal?: AbortSignal): Promise<HeldPrice[]> {
  return send(`${PRICES}/held?limit=${HELD_PRICE_LIMIT}`, { signal });
}

export function decidePrice(id: number, decision: 'accept' | 'reject'): Promise<void> {
  return post(`${PRICES}/held/${id}/${decision}`);
}

export function companyActions(id: string, signal?: AbortSignal): Promise<CorporateAction[]> {
  return send(`${one(COMPANIES, id)}/actions?limit=500`, { signal });
}

export function addAction(id: string, body: object): Promise<CorporateAction> {
  return post(`${one(COMPANIES, id)}/actions`, body);
}

export function cancelAction(id: number): Promise<CorporateAction> {
  return post(`/api/v1/actions/${id}/cancel`);
}

export function ruleSets(signal?: AbortSignal): Promise<RuleSet[]> {
  return send(`${RESEARCH}/rule-sets?limit=${SHORTLIST_LIMIT}`, { signal });
}

export function addRuleSet(name: string, rules: object): Promise<RuleSet> {
  return post(`${RESEARCH}/rule-sets`, { name, rules });
}

export function screen(rules: object, asOf: string): Promise<Screen> {
  return post(`${RESEARCH}/screen`, { asOf, rules });
}

export function saveShortlist(name: string, rules: object, asOf: string): Promise<Shortlist> {
  return post(`${RESEARCH}/shortlists`, { name, asOf, rules });
}

export function shortlists(signal?: AbortSignal): Promise<ShortlistSummary[]> {
  return send(`${RESEARCH}/shortlists?limit=${SHORTLIST_LIMIT}`, { signal });
}

export function shortlist(id: string, signal?: AbortSignal): Promise<Shortlist> {
  return send(one(`${RESEARCH}/shortlists`, id), { signal });
}

export function analysisState(signal?: AbortSignal): Promise<AnalysisState> {
  return send('/api/v1/analysis/state', { signal });
}

export function explanationPreview(id: string): Promise<ExplanationPreview> {
  return send(`${one(COMPANIES, id)}/explanation/preview`, {});
}

export async function companyExplanation(id: string, signal?: AbortSignal): Promise<Explanation | null> {
  try {
    return await send<Explanation>(`${one(COMPANIES, id)}/explanation`, { signal });
  } catch (error) {
    // Only a company already on screen is asked about, so "not found" means none is written.
    if (error instanceof Refused) {
      return null;
    }
    throw error;
  }
}

export function requestExplanation(id: string, contentHash: string): Promise<{ runId: string }> {
  return post(`${one(COMPANIES, id)}/explanation`, { contentHash });
}

export function notesPreview(documentId: string, pages: number[]): Promise<NotesPreview> {
  return send(`${one(DOCUMENTS, documentId)}/notes/preview?pages=${pages.join(',')}`, {});
}

export function requestNotes(documentId: string, pages: number[], contentHash: string): Promise<{ runId: string }> {
  return post(`${one(DOCUMENTS, documentId)}/notes`, { pages, contentHash });
}

export function companyNotes(id: string, signal?: AbortSignal): Promise<ReportNote[]> {
  return send(`${one(COMPANIES, id)}/notes`, { signal });
}

export interface RunState {
  status: RunStatus;
  /** The server's own record of what went wrong last, or null. */
  lastError: string | null;
}

export async function runState(id: string, signal?: AbortSignal): Promise<RunState> {
  const detail = await send<{ run: { status: RunStatus }; steps: { lastError: string | null }[] }>(one('/api/v1/runs', id), { signal });
  return { status: detail.run.status, lastError: detail.steps.find((step) => step.lastError)?.lastError ?? null };
}

export function get<T>(url: string, signal?: AbortSignal): Promise<T> {
  return send(url, { signal });
}

export function post<T>(url: string, body?: unknown): Promise<T> {
  return change('POST', url, body);
}

/** Every change goes through here: the server refuses one without the token from its cookie. */
function change<T>(
  method: 'POST' | 'PUT' | 'DELETE',
  url: string,
  body?: unknown,
  extra?: Record<string, string>,
): Promise<T> {
  const headers: Record<string, string> = { 'X-XSRF-TOKEN': csrfToken(), ...extra };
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
  const response = await answered(url, init);
  const text = await response.text();
  return (text === '' ? undefined : JSON.parse(text)) as T;
}

async function answered(url: string, init: RequestInit): Promise<Response> {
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
  return response;
}
