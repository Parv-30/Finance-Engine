import type { ActivityKind, InterestsClient, ItemRef, ItemType, Profile, SuggestionList } from '../interestsApi.ts';

export const MAX_TOPICS = 5;
/** A change reaches the suggestions a few seconds late (RFC 0008), so they are asked for again. */
const AGAIN_AFTER_MS = 4000;

export interface ForYouState {
  profile: Profile | null;
  companies: SuggestionList | null;
  funds: SuggestionList | null;
  fundsNotLoaded: boolean;
  loadFailed: boolean;
  text: string;
  /** Topics as edited and not yet saved; null when nothing was edited. */
  chips: string[] | null;
  /** The hint saved on this visit, shown until the learned topics catch up. */
  hint: string[] | null;
  adding: boolean;
  /** Cards dismissed on this visit, which keep their place with an Undo. */
  hidden: string[];
  why: string[];
  all: ItemType[];
  confirming: boolean;
  /** What could not be done: a card's key, or 'find', 'hint', 'erase' or 'rebuild'. */
  failed: string | null;
}

export const keyOf = (item: ItemRef) => `${item.type}:${item.id}`;

/** The topics in the chips: as edited, as just saved, or those an earlier hint left. */
export function chipsOf(state: ForYouState): string[] {
  const fromHint = state.profile?.learned.filter((topic) => topic.counts.HINT).map((topic) => topic.topic) ?? [];
  return state.chips ?? state.hint ?? fromHint.slice(0, MAX_TOPICS);
}

/** The server no longer lists a dismissed item, so its old card is put back where it was. */
function keepHidden(before: SuggestionList | null, after: SuggestionList, hidden: string[]): SuggestionList {
  const items = [...after.items];
  before?.items.forEach((item, index) => {
    if (hidden.includes(keyOf(item)) && !items.some((other) => keyOf(other) === keyOf(item))) {
      items.splice(index, 0, item);
    }
  });
  return { ...after, items };
}

const toggled = <T>(list: T[], value: T) => (list.includes(value) ? list.filter((other) => other !== value) : [...list, value]);

export function createForYou(api: InterestsClient, later = (run: () => void) => void setTimeout(run, AGAIN_AFTER_MS)) {
  let state: ForYouState = {
    profile: null,
    companies: null,
    funds: null,
    fundsNotLoaded: false,
    loadFailed: false,
    text: '',
    chips: null,
    hint: null,
    adding: false,
    hidden: [],
    why: [],
    all: [],
    confirming: false,
    failed: null,
  };
  let latest = 0;
  const listeners = new Set<() => void>();
  const set = (changes: Partial<ForYouState>) => {
    state = { ...state, ...changes };
    listeners.forEach((listener) => listener());
  };

  async function load() {
    const mine = ++latest;
    try {
      const [profile, companies, funds] = await Promise.all([api.profile(), api.suggestions('COMPANY'), api.suggestions('FUND')]);
      const fundsNotLoaded = funds.items.length === 0 && (await api.fundsNotLoaded().catch(() => false));
      if (mine === latest) {
        set({
          profile,
          companies: keepHidden(state.companies, companies, state.hidden),
          funds: keepHidden(state.funds, funds, state.hidden),
          fundsNotLoaded,
          loadFailed: false,
        });
      }
    } catch {
      if (mine === latest) {
        set({ loadFailed: true });
      }
    }
  }

  /** Makes one change, then shows what the server now says. */
  async function change(name: string, send: () => Promise<unknown>, done: () => Partial<ForYouState> = () => ({})) {
    set({ failed: null });
    try {
      await send();
    } catch {
      set({ failed: name });
      return;
    }
    set(done());
    later(() => void load());
    await load();
  }

  return {
    get: () => state,
    subscribe: (listener: () => void) => {
      listeners.add(listener);
      return () => {
        listeners.delete(listener);
      };
    },
    load,
    setText: (text: string) => set({ text }),
    find: async () => {
      if (state.text.trim() === '') {
        return;
      }
      set({ failed: null });
      try {
        const { topics } = await api.match(state.text);
        // Nothing matched: the whole list is the way to choose.
        set(topics.length > 0 ? { chips: topics.slice(0, MAX_TOPICS) } : { adding: true });
      } catch {
        set({ failed: 'find' });
      }
    },
    toggleAdding: () => set({ adding: !state.adding }),
    addTopic: (slug: string) => {
      const chips = chipsOf(state);
      if (chips.length < MAX_TOPICS && !chips.includes(slug)) {
        set({ chips: [...chips, slug] });
      }
    },
    removeTopic: (slug: string) => set({ chips: chipsOf(state).filter((other) => other !== slug) }),
    saveHint: () => {
      const topics = chipsOf(state);
      return change('hint', () => api.setHint(topics), () => ({ hint: topics, chips: null, adding: false, text: '' }));
    },
    record: (kind: ActivityKind, item: ItemRef) =>
      change(
        keyOf(item),
        () => api.record(kind, item),
        () => {
          const others = state.hidden.filter((key) => key !== keyOf(item));
          return { hidden: kind === 'DISMISSED' ? [...others, keyOf(item)] : others };
        },
      ),
    toggleWhy: (key: string) => set({ why: toggled(state.why, key) }),
    showMore: (type: ItemType) => set({ all: [...state.all, type] }),
    confirmErase: (confirming: boolean) => set({ confirming }),
    erase: () => change('erase', api.reset, () => ({ confirming: false, chips: null, hint: null, hidden: [], companies: null, funds: null })),
    rebuild: () => change('rebuild', api.rebuild),
  };
}

export type ForYouActions = ReturnType<typeof createForYou>;
