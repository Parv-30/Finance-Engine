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

/** The server said no to a decision, and the message says why in words meant for the owner. */
export class Refused extends Error {}

export const HELD_LIMIT = 200;

const MARKET_DATA = '/api/v1/marketdata';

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

/** Every change goes through here: the server refuses one without the token from its cookie. */
export function post<T>(url: string, body?: unknown): Promise<T> {
  const headers: Record<string, string> = { 'X-XSRF-TOKEN': csrfToken() };
  if (body !== undefined) {
    headers['Content-Type'] = 'application/json';
  }
  return send(url, { method: 'POST', headers, body: body === undefined ? undefined : JSON.stringify(body) });
}

function csrfToken(): string {
  const cookie = document.cookie.split('; ').find((pair) => pair.startsWith('XSRF-TOKEN='));
  return cookie ? decodeURIComponent(cookie.slice('XSRF-TOKEN='.length)) : '';
}

async function send<T>(url: string, init: RequestInit): Promise<T> {
  const response = await fetch(url, init);
  if (response.status === 409) {
    const problem = (await response.json().catch(() => null)) as { detail?: unknown } | null;
    if (typeof problem?.detail === 'string') {
      throw new Refused(problem.detail);
    }
  }
  if (!response.ok) {
    throw new Error(`Request failed with status ${response.status}`);
  }
  const text = await response.text();
  return (text === '' ? undefined : JSON.parse(text)) as T;
}
