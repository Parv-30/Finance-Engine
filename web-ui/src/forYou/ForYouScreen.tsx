import { useEffect, useState, useSyncExternalStore } from 'react';
import type { Scheme } from '../api.ts';
import { interestsClient } from '../interestsApi.ts';
import { HintBox } from './HintBox.tsx';
import { Learned, Saved } from './Learned.tsx';
import { createForYou, type ForYouActions, type ForYouState } from './store.ts';
import { SuggestionSection } from './SuggestionSection.tsx';

interface Props {
  /** A fund has no address of its own, so the app is told which one to open. */
  onOpenFund?: (fund: Scheme) => void;
}

export function ForYouScreen({ onOpenFund }: Props) {
  const [store] = useState(() => createForYou(interestsClient));
  const state = useSyncExternalStore(store.subscribe, store.get, store.get);
  useEffect(() => void store.load(), [store]);

  return <ForYouView state={state} actions={store} onOpenFund={onOpenFund} />;
}

export function ForYouView({ state, actions, onOpenFund }: Props & { state: ForYouState; actions: ForYouActions }) {
  const { profile, companies, funds } = state;
  const noInterests = profile?.learned.length === 0;
  const anything = profile && profile.learned.length + profile.saved.length + profile.dismissed.length > 0;

  return (
    <div className="fy">
      <h1>For you</h1>
      <p className="lab">Matches your interests. Not advice.</p>
      {state.loadFailed && <p role="alert">Suggestions could not load. Try again.</p>}
      {!profile && !state.loadFailed && (
        <p className="lab" role="status">
          Loading&hellip;
        </p>
      )}
      {profile && (
        <>
          <HintBox state={state} actions={actions} />
          {noInterests && <p className="fy-empty">Tell me what you are curious about.</p>}
          {!noInterests && companies && funds && (
            <>
              <SuggestionSection type="COMPANY" list={companies} state={state} actions={actions} />
              <SuggestionSection type="FUND" list={funds} state={state} actions={actions} onOpenFund={onOpenFund} />
            </>
          )}
          {anything && (
            <div className="fy-below">
              <Saved state={state} actions={actions} onOpenFund={onOpenFund} />
              <Learned state={state} actions={actions} />
            </div>
          )}
        </>
      )}
    </div>
  );
}
