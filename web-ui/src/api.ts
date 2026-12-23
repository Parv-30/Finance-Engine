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

const MARKET_DATA = '/api/v1/marketdata';

export function searchSchemes(text: string, signal?: AbortSignal): Promise<Scheme[]> {
  return send(`${MARKET_DATA}/schemes?q=${encodeURIComponent(text)}&limit=20`, { signal });
}

export function navSeries(schemeCode: number, signal?: AbortSignal): Promise<NavPoint[]> {
  return send(`${MARKET_DATA}/navs?scheme=${schemeCode}&from=1900-01-01&to=9999-12-31`, { signal });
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
  if (!response.ok) {
    throw new Error(`Request failed with status ${response.status}`);
  }
  const text = await response.text();
  return (text === '' ? undefined : JSON.parse(text)) as T;
}
