import { Failed, get, post } from './api.ts';

/** The requests of RFC 0008 section 8. Every decimal is a string, as the server sends it. */
export type ItemType = 'COMPANY' | 'FUND';
export type ActivityKind = 'OPENED' | 'SAVED' | 'UNSAVED' | 'DISMISSED' | 'UNDISMISSED';
export type Signal = 'HINT' | 'SAVE' | 'SHORTLIST' | 'DISMISS' | 'OPEN';

/** A company's UUID or a fund's scheme code. */
export interface ItemRef {
  type: ItemType;
  id: string;
}

export interface InterestItem extends ItemRef {
  name: string;
}

export interface Topic {
  slug: string;
  name: string;
}

export interface Profile {
  topics: Topic[];
  /** The topic is a slug; the share is from 0 to 1. */
  learned: { topic: string; strength: string; share: string; counts: Partial<Record<Signal, number>> }[];
  saved: InterestItem[];
  dismissed: InterestItem[];
  graph: { state: 'OFF' | 'UNAVAILABLE' | 'BEHIND' | 'IN_SYNC'; lastSynced: string | null };
}

export interface Suggestion extends InterestItem {
  match: string;
  reason: string;
  path: { kind: 'INTEREST' | 'RELATED' | 'ITEM'; label: string }[];
}

export interface SuggestionList {
  method: 'GRAPH' | 'SIMPLE';
  untaggedCompanies: number;
  /** False while fund history is not loaded, so that no fund is suggested. */
  fundsLoaded: boolean;
  items: Suggestion[];
}

export interface TopicTag {
  topic: string;
  source: 'SEED_FILE' | 'OWNER';
  detail: string;
}

export interface HintMatch {
  topics: string[];
  matchedBy: 'WORDS' | 'MODEL';
}

const INTERESTS = '/api/v1/interests';
const LIMIT = 20;
const topicsOf = (id: string) => `/api/v1/companies/${encodeURIComponent(id)}/topics`;

export const interestsClient = {
  profile: () => get<Profile>(INTERESTS),
  suggestions: (type: ItemType) => get<SuggestionList>(`/api/v1/suggestions?type=${type}&limit=${LIMIT}`),
  companyTopics: (id: string) => get<TopicTag[]>(topicsOf(id)),
  setCompanyTopics: (id: string, topics: string[]) => change('PUT', topicsOf(id), { topics }),
  match: (text: string) => post<HintMatch>(`${INTERESTS}/hint/match`, { text, useModel: false }),
  setHint: (topics: string[]) => change('PUT', `${INTERESTS}/hint`, { topics }),
  record: (kind: ActivityKind, { type, id }: ItemRef) => post<void>(`${INTERESTS}/activity`, { kind, type, id }),
  reset: () => change('DELETE', INTERESTS),
  rebuild: () => post<void>(`${INTERESTS}/graph/rebuild`),
};

export type InterestsClient = typeof interestsClient;

// api.ts offers only POST for changes, so PUT and DELETE carry the token here in the same way.
async function change(method: 'PUT' | 'DELETE', url: string, body?: object): Promise<void> {
  const token = document.cookie.split('; ').find((pair) => pair.startsWith('XSRF-TOKEN='));
  const headers: Record<string, string> = { 'X-XSRF-TOKEN': token ? decodeURIComponent(token.slice('XSRF-TOKEN='.length)) : '' };
  if (body !== undefined) {
    headers['Content-Type'] = 'application/json';
  }
  const response = await fetch(url, { method, headers, body: body && JSON.stringify(body) });
  if (!response.ok) {
    throw new Failed(response.status);
  }
}
