import { useEffect, useState } from 'react';
import { Failed } from './api.ts';
import { interestsClient, type InterestsClient, type ItemRef, type ItemType } from './interestsApi.ts';

export type SaveState = 'idle' | 'sending' | 'saved' | 'failed' | 'unsavable';

/** A signal for the suggestions only, so a failure is not the owner's concern. */
export async function recordOpen(item: ItemRef, api: Pick<InterestsClient, 'record'> = interestsClient): Promise<void> {
  try {
    await api.record('OPENED', item);
  } catch {
    // The page stays as it is.
  }
}

export function useRecordOpen(type: ItemType, id: string, wanted = true): void {
  useEffect(() => {
    if (wanted) {
      void recordOpen({ type, id });
    }
  }, [type, id, wanted]);
}

export async function saveItem(item: ItemRef, show: (state: SaveState) => void, api: Pick<InterestsClient, 'record'> = interestsClient): Promise<void> {
  show('sending');
  try {
    await api.record('SAVED', item);
    show('saved');
  } catch (error) {
    // The server does not know the fund, so sending it again cannot work.
    const unknownFund = item.type === 'FUND' && error instanceof Failed && error.status === 404;
    show(unknownFund ? 'unsavable' : 'failed');
  }
}

export function SaveView({ state, onSave }: { state: SaveState; onSave?: () => void }) {
  if (state === 'unsavable') {
    return (
      <span className="save" role="alert">
        This fund cannot be saved
      </span>
    );
  }
  return (
    <span className="save">
      <button type="button" className="act" disabled={state === 'sending' || state === 'saved'} onClick={onSave}>
        {state === 'saved' ? 'Saved' : 'Save'}
      </button>
      {state === 'failed' && <span role="alert">Not saved. Try again.</span>}
    </span>
  );
}

export function SaveButton({ type, id }: ItemRef) {
  const [state, setState] = useState<SaveState>('idle');
  return <SaveView state={state} onSave={() => void saveItem({ type, id }, setState)} />;
}
