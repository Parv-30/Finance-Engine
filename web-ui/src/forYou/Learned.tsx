import type { Scheme } from '../api.ts';
import type { Profile, Signal } from '../interestsApi.ts';
import { ItemName } from './ItemName.tsx';
import { keyOf, type ForYouActions, type ForYouState } from './store.ts';

interface Props {
  state: ForYouState;
  actions: ForYouActions;
  onOpenFund?: (fund: Scheme) => void;
}

const SIGNALS: [Signal, string, string][] = [
  ['HINT', 'hint', 'hint'],
  ['OPEN', 'open', 'opens'],
  ['SAVE', 'save', 'saves'],
  ['SHORTLIST', 'shortlist', 'shortlists'],
  ['DISMISS', 'not for me', 'not for me'],
];
// The browser only writes the server's share as a percentage; the digits go in as text.
const PERCENT = new Intl.NumberFormat('en-IN', { style: 'percent', maximumFractionDigits: 0 });

function countsOf(counts: Profile['learned'][number]['counts']): string {
  return SIGNALS.flatMap(([signal, one, many]) => {
    const count = counts[signal];
    if (!count) {
      return [];
    }
    return signal === 'HINT' ? ['Hint'] : [`${count} ${count === 1 ? one : many}`];
  }).join(', ');
}

export function Saved({ state, actions, onOpenFund }: Props) {
  const saved = state.profile?.saved ?? [];
  if (saved.length === 0) {
    return null;
  }
  return (
    <details className="section">
      <summary>Saved ({saved.length})</summary>
      <div>
        <ul className="fy-list">
          {saved.map((item) => (
            <li key={keyOf(item)}>
              <ItemName item={item} onOpenFund={onOpenFund} />
              <button type="button" className="linklike" onClick={() => void actions.record('UNSAVED', item)}>
                Unsave
              </button>
              {state.failed === keyOf(item) && <span role="alert">Not saved. Try again.</span>}
            </li>
          ))}
        </ul>
      </div>
    </details>
  );
}

export function Learned({ state, actions }: Props) {
  const { topics, learned, dismissed, graph } = state.profile!;
  const nameOf = (slug: string) => topics.find((topic) => topic.slug === slug)?.name ?? slug;

  return (
    <details className="section">
      <summary>What I have learned</summary>
      <div>
        {learned.map((topic) => (
          <details key={topic.topic} className="fy-topic">
            <summary>
              <span>{nameOf(topic.topic)}</span>
              <svg className="meter" viewBox="0 0 1 1" preserveAspectRatio="none" aria-hidden="true">
                <rect className="track" width="1" height="1" />
                <rect className="fill" width={topic.share} height="1" />
              </svg>
              <span>{PERCENT.format(topic.share as `${number}`)}</span>
            </summary>
            <p className="lab">{countsOf(topic.counts)}</p>
          </details>
        ))}
        {dismissed.length > 0 && (
          <details className="fy-hidden">
            <summary>Hidden ({dismissed.length})</summary>
            <ul className="fy-list">
              {dismissed.map((item) => (
                <li key={keyOf(item)}>
                  <span>{item.name}</span>
                  <button type="button" className="linklike" onClick={() => void actions.record('UNDISMISSED', item)}>
                    Undo
                  </button>
                  {state.failed === keyOf(item) && <span role="alert">Not saved. Try again.</span>}
                </li>
              ))}
            </ul>
          </details>
        )}
        <div className="fy-status">
          <span className="lab">{statusLine(graph)}</span>
          {graph.state !== 'OFF' && (
            <button type="button" className="linklike" onClick={() => void actions.rebuild()}>
              Rebuild
            </button>
          )}
        </div>
        {state.failed === 'rebuild' && <p role="alert">Could not rebuild. Try again.</p>}
        {state.confirming ? (
          <div className="confirm">
            <p>Erase your hint, saves, hidden items and what was learned? Company topics stay. This cannot be undone.</p>
            <div className="actions">
              <button type="button" className="act fill" onClick={() => void actions.erase()}>
                Yes, erase
              </button>
              <button type="button" className="act" onClick={() => actions.confirmErase(false)}>
                Cancel
              </button>
            </div>
          </div>
        ) : (
          <div className="fy-erase">
            <button type="button" className="linklike" onClick={() => actions.confirmErase(true)}>
              Erase everything learned
            </button>
          </div>
        )}
        {state.failed === 'erase' && <p role="alert">Could not erase. Try again.</p>}
      </div>
    </details>
  );
}

function statusLine({ state, lastSynced }: Profile['graph']): string {
  switch (state) {
    case 'OFF':
      return 'Using the simple method (Neo4j is off)';
    case 'UNAVAILABLE':
      return 'Using the simple method (Neo4j cannot be reached)';
    case 'BEHIND':
      return 'Catching up';
    case 'IN_SYNC': {
      const time = lastSynced && new Date(lastSynced).toLocaleTimeString('en-GB', { hour: '2-digit', minute: '2-digit' });
      return time ? `Up to date, ${time}` : 'Up to date';
    }
  }
}
