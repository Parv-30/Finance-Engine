import { useEffect, useState, useSyncExternalStore } from 'react';
import { companyDocuments, companyScore, companyStatements, type Company, type CompanyScore } from './api.ts';
import { Collection } from './Collection.tsx';
import { CompanyForm } from './CompanyForm.tsx';
import { Business, Figures, SharePrice } from './CompanyHistory.tsx';
import { INDUSTRIES, STATUSES } from './companies.ts';
import { formatDate } from './format.ts';
import { interestsClient, type InterestsClient, type Topic, type TopicTag } from './interestsApi.ts';
import { Loaded, Section } from './parts.tsx';
import { localDate } from './portfolio.ts';
import { SaveButton, useRecordOpen } from './SaveButton.tsx';
import { Measures, priceLine, ScoreSummary } from './ScoreView.tsx';
import { ShareChanges } from './ShareChanges.tsx';
import { useReloadable } from './usePortfolio.ts';

export function CompanyPage({ company, theme }: { company: Company; theme: string }) {
  const score = useReloadable((signal) => companyScore(company.id, localDate(new Date()), signal));
  const [editing, setEditing] = useState(false);
  useRecordOpen('COMPANY', company.id);
  return (
    <>
      <p>
        <a href="#/companies">&larr; All companies</a>
      </p>
      <div className="heading">
        <h1>{company.name}</h1>
        <SaveButton type="COMPANY" id={company.id} />
      </div>
      <CompanyTopics companyId={company.id} />
      <p className="lab">
        {INDUSTRIES[company.industry]} &middot; {STATUSES[company.status]}
        {score.value && (
          <>
            {' '}
            &middot; Figures to {score.value.periodEnd ? formatDate(score.value.periodEnd) : 'not known'} &middot;{' '}
            {priceLine(score.value)}
          </>
        )}
      </p>
      <p>
        <a href={`#/companies/${encodeURIComponent(company.id)}/explanation`}>The score in plain words &rarr;</a>{' '}
        &middot; <a href={`#/companies/${encodeURIComponent(company.id)}/notes`}>Risks noted in the reports &rarr;</a>
      </p>
      <Loaded from={score}>{(value) => <Details company={company} score={value} theme={theme} />}</Loaded>
      <Section title="Documents and collection">
        <Collection companyId={company.id} />
      </Section>
      <Section title="Changes to the shares" hint="splits, free extra shares, mergers">
        <ShareChanges company={company} />
      </Section>
      <Section title="Company details" hint="name, share codes, status">
        {company.isins.map(({ isin, fromDate }) => (
          <p key={isin}>
            Share code {isin}
            {fromDate && `, used from ${formatDate(fromDate)}`}
          </p>
        ))}
        {company.symbol && <p>Exchange symbol {company.symbol}</p>}
        {company.note && <p className="typed">{company.note}</p>}
        {editing ? (
          <CompanyForm company={company} onSaved={() => setEditing(false)} onCancel={() => setEditing(false)} />
        ) : (
          <button type="button" className="act" onClick={() => setEditing(true)}>
            Change details
          </button>
        )}
      </Section>
    </>
  );
}

function Details({ company, score, theme }: { company: Company; score: CompanyScore; theme: string }) {
  return (
    <>
      <ScoreSummary score={score} />
      {score.industry !== 'INSURER' && (
        <Section title="Why this score" hint="each measure">
          <Measures score={score} />
        </Section>
      )}
      <Section title="The business over time" hint="sales, profit, loans, share price">
        <Statements companyId={company.id} score={score} />
        <h3>Share price</h3>
        <SharePrice companyId={company.id} theme={theme} />
      </Section>
      <Section title="Figures and their sources">
        <Statements companyId={company.id} score={score} sources />
      </Section>
    </>
  );
}

export function Statements({ companyId, score, sources }: { companyId: string; score: CompanyScore; sources?: boolean }) {
  const loaded = useReloadable(async (signal) => {
    const [statements, documents] = await Promise.all([companyStatements(companyId, signal), companyDocuments(companyId, signal)]);
    return { statements, documents };
  });
  return (
    <Loaded from={loaded}>
      {({ statements, documents }) =>
        sources ? (
          <Figures score={score} statements={statements} documents={documents} />
        ) : (
          <Business score={score} statements={statements} />
        )
      }
    </Loaded>
  );
}

interface TopicsState {
  all: Topic[];
  /** Null while not known, and then the page says nothing about topics. */
  tags: TopicTag[] | null;
  /** The ticks while the list is open; null while it is closed. */
  draft: string[] | null;
  saving: boolean;
  failed: boolean;
}

type TopicsApi = Pick<InterestsClient, 'profile' | 'companyTopics' | 'setCompanyTopics'>;

export function createCompanyTopics(companyId: string, api: TopicsApi = interestsClient) {
  let state: TopicsState = { all: [], tags: null, draft: null, saving: false, failed: false };
  const listeners = new Set<() => void>();
  const set = (changes: Partial<TopicsState>) => {
    state = { ...state, ...changes };
    listeners.forEach((listener) => listener());
  };

  async function load() {
    try {
      const [{ topics }, tags] = await Promise.all([api.profile(), api.companyTopics(companyId)]);
      set({ all: topics, tags });
    } catch {
      set({ tags: null });
    }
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
    edit: () => set({ draft: state.tags?.map((tag) => tag.topic) ?? [], failed: false }),
    cancel: () => set({ draft: null, failed: false }),
    toggle: (slug: string) => {
      const draft = state.draft ?? [];
      set({ draft: draft.includes(slug) ? draft.filter((other) => other !== slug) : [...draft, slug] });
    },
    done: async () => {
      if (!state.draft || state.saving) {
        return;
      }
      set({ saving: true, failed: false });
      try {
        await api.setCompanyTopics(companyId, state.draft);
      } catch {
        set({ saving: false, failed: true });
        return;
      }
      await load();
      set({ saving: false, draft: null });
    },
  };
}

const sourceOf = (tag: TopicTag) => (tag.source === 'OWNER' ? 'Tagged by you' : `Tagged: ${tag.detail}`);

export function TopicsView({ state, actions }: { state: TopicsState; actions: ReturnType<typeof createCompanyTopics> }) {
  const { all, tags, draft, saving, failed } = state;
  if (!tags) {
    return null;
  }
  if (!draft) {
    const names = tags.map((tag) => all.find((topic) => topic.slug === tag.topic)?.name ?? tag.topic);
    return (
      <div className="heading topics">
        <span>{names.join(' \u00b7 ') || 'No topic yet'}</span>
        <button type="button" className="linklike" onClick={actions.edit}>
          Edit topics
        </button>
      </div>
    );
  }
  return (
    <fieldset className="topics">
      <legend>Topics</legend>
      {all.map((topic) => {
        const tag = tags.find((candidate) => candidate.topic === topic.slug);
        return (
          <label key={topic.slug} className="choice">
            <input type="checkbox" checked={draft.includes(topic.slug)} onChange={() => actions.toggle(topic.slug)} /> {topic.name}
            {tag && <span className="lab"> {sourceOf(tag)}</span>}
          </label>
        );
      })}
      <div className="actions">
        <button type="button" className="act fill" disabled={saving} onClick={() => void actions.done()}>
          Done
        </button>
        <button type="button" className="act" disabled={saving} onClick={actions.cancel}>
          Cancel
        </button>
      </div>
      {failed && <p role="alert">Not saved. Try again.</p>}
    </fieldset>
  );
}

function CompanyTopics({ companyId }: { companyId: string }) {
  const [store] = useState(() => createCompanyTopics(companyId));
  const state = useSyncExternalStore(store.subscribe, store.get, store.get);
  useEffect(() => void store.load(), [store]);

  return <TopicsView state={state} actions={store} />;
}
