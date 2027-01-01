import { chipsOf, MAX_TOPICS, type ForYouActions, type ForYouState } from './store.ts';

export function HintBox({ state, actions }: { state: ForYouState; actions: ForYouActions }) {
  const chips = chipsOf(state);
  const topics = state.profile?.topics ?? [];
  const nameOf = (slug: string) => topics.find((topic) => topic.slug === slug)?.name ?? slug;

  return (
    <section aria-label="Your interests">
      <form
        className="ask"
        onSubmit={(event) => {
          event.preventDefault();
          void actions.find();
        }}
      >
        <input
          aria-label="What are you curious about?"
          placeholder="What are you curious about?"
          maxLength={200}
          value={state.text}
          onChange={(event) => actions.setText(event.target.value)}
        />
        <button type="submit" className="act fill">
          Find
        </button>
      </form>
      {state.failed === 'find' && <p role="alert">Could not find topics. Try again.</p>}
      <div className="fy-chips">
        {chips.map((slug) => (
          <button key={slug} type="button" className="fy-chip" aria-label={`Remove ${nameOf(slug)}`} onClick={() => actions.removeTopic(slug)}>
            {nameOf(slug)} ×
          </button>
        ))}
        {chips.length < MAX_TOPICS && (
          <button type="button" className="linklike" aria-expanded={state.adding} onClick={() => actions.toggleAdding()}>
            + Add
          </button>
        )}
        {state.chips !== null && (
          <button type="button" className="act" disabled={chips.length === 0} onClick={() => void actions.saveHint()}>
            Save interests
          </button>
        )}
      </div>
      {state.adding && chips.length < MAX_TOPICS && (
        <div className="fy-topics">
          {topics
            .filter((topic) => !chips.includes(topic.slug))
            .map((topic) => (
              <button key={topic.slug} type="button" className="fy-chip" onClick={() => actions.addTopic(topic.slug)}>
                {topic.name}
              </button>
            ))}
        </div>
      )}
      {state.failed === 'hint' && <p role="alert">Not saved. Try again.</p>}
    </section>
  );
}
