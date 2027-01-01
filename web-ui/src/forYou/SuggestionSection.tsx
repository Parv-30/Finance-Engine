import type { Scheme } from '../api.ts';
import type { ItemType, Suggestion, SuggestionList } from '../interestsApi.ts';
import { ItemName } from './ItemName.tsx';
import { keyOf, type ForYouActions, type ForYouState } from './store.ts';

const SHOWN = 3;
const STEP_WORDS = { INTEREST: 'your interest', RELATED: 'related' };

interface Props {
  type: ItemType;
  list: SuggestionList;
  state: ForYouState;
  actions: ForYouActions;
  onOpenFund?: (fund: Scheme) => void;
}

export function SuggestionSection({ type, list, state, actions, onOpenFund }: Props) {
  const saved = new Set(state.profile?.saved.map(keyOf));
  const items = list.items.filter((item) => !saved.has(keyOf(item)));
  const shown = state.all.includes(type) ? items : items.slice(0, SHOWN);
  const funds = type === 'FUND';
  const untagged = list.untaggedCompanies;

  return (
    <section className="fy-section">
      <h2>{funds ? 'Funds' : 'Companies'}</h2>
      {items.length === 0 ? (
        <p className="fy-empty">
          {!funds ? 'No loaded company matches yet.' : state.fundsNotLoaded ? 'Funds appear after fund history is loaded.' : 'No fund matches yet.'}
        </p>
      ) : (
        <ul className="fy-cards">
          {shown.map((item) => (
            <li key={keyOf(item)}>
              <Card item={item} state={state} actions={actions} onOpenFund={onOpenFund} />
            </li>
          ))}
        </ul>
      )}
      {items.length > shown.length && (
        <button type="button" className="linklike" onClick={() => actions.showMore(type)}>
          Show more
        </button>
      )}
      {!funds && untagged > 0 && <p className="lab">{untagged === 1 ? '1 company has no topic yet.' : `${untagged} companies have no topic yet.`}</p>}
      {funds && items.length > 0 && <p className="lab">Equal matches are ordered by past returns.</p>}
    </section>
  );
}

function Card({ item, state, actions, onOpenFund }: Omit<Props, 'type' | 'list'> & { item: Suggestion }) {
  const key = keyOf(item);
  const failed = state.failed === key && <p role="alert">Not saved. Try again.</p>;

  if (state.hidden.includes(key)) {
    return (
      <>
        <p className="lab">
          Hidden.{' '}
          <button type="button" className="linklike" onClick={() => void actions.record('UNDISMISSED', item)}>
            Undo
          </button>
        </p>
        {failed}
      </>
    );
  }
  const open = state.why.includes(key);
  return (
    <>
      <div className="fy-card">
        <div>
          <h3>
            <ItemName item={item} onOpenFund={onOpenFund} />
          </h3>
          <p className="lab">
            {item.path
              .filter((step) => step.kind !== 'ITEM')
              .map((step) => step.label)
              .join(' → ')}
          </p>
        </div>
        <div className="fy-actions">
          <button type="button" className="linklike" aria-expanded={open} onClick={() => actions.toggleWhy(key)}>
            {open ? 'Close' : 'Why?'}
          </button>
          <button type="button" className="linklike" onClick={() => void actions.record('SAVED', item)}>
            Save
          </button>
          <button type="button" className="linklike" onClick={() => void actions.record('DISMISSED', item)}>
            Not for me
          </button>
        </div>
      </div>
      {failed}
      {open && (
        <div className="fy-why">
          <ol className="fy-path">
            {item.path.map((step, index) => (
              <li key={index}>
                <span>{step.label}</span>
                <small>{step.kind === 'ITEM' ? item.type.toLowerCase() : STEP_WORDS[step.kind]}</small>
              </li>
            ))}
          </ol>
          <p className="lab typed">{item.reason}</p>
        </div>
      )}
    </>
  );
}
