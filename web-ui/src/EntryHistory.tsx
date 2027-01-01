import { entryChanges, type EntryChange } from './api.ts';
import { formatDate, formatNav } from './format.ts';
import { formatMoney, formatUnits, localDate } from './portfolio.ts';
import { useReloadable } from './usePortfolio.ts';

const words = (names: Record<string, string>) => (value: string) => names[value] ?? value;

// Only these are shown; the rest are codes the owner has no use for.
const FIELDS: [string, string, (value: string) => string][] = [
  ['amount', 'Amount', (value) => formatMoney(value)],
  ['tradeDate', 'Date', formatDate],
  ['units', 'Units', formatUnits],
  ['nav', 'Price', formatNav],
  ['navDate', 'Price date', formatDate],
  ['status', 'Status', words({ PENDING: 'Waiting for a price', ALLOTTED: 'Counted', SKIPPED: 'Not counted' })],
  ['payment', 'Payment', words({ CONFIRMED: 'Went through', FAILED: 'Failed' })],
  ['dayOfMonth', 'Day', String],
  ['startDate', 'Start date', formatDate],
  ['endDate', 'End date', formatDate],
];

const DID = { CREATED: 'Added', CHANGED: 'Changed', DELETED: 'Deleted' };

function lines({ before, after }: EntryChange): string[] {
  return FIELDS.flatMap(([field, label, format]) => {
    const was = before?.[field] ?? null;
    const is = after?.[field] ?? null;
    const said = (value: string | null) => (value === null ? 'none' : format(value));
    if (before && after) {
      return was === is ? [] : [`${label}: ${said(was)} \u2192 ${said(is)}`];
    }
    const only = after ? is : was;
    return only === null ? [] : [`${label}: ${format(only)}`];
  });
}

function when(at: string): string {
  const time = new Date(at);
  const two = (value: number) => String(value).padStart(2, '0');
  return `${formatDate(localDate(time))}, ${two(time.getHours())}:${two(time.getMinutes())}`;
}

export function HistoryList({ changes }: { changes: EntryChange[] }) {
  if (changes.length === 0) {
    return <p>No changes are recorded.</p>;
  }
  return (
    <>
      {[...changes].reverse().map((change, index) => (
        <p key={changes.length - index}>
          {DID[change.action]} {change.automatic ? 'by the app' : 'by you'} &middot; {when(change.at)}
          {lines(change).map((line) => (
            <span key={line} className="block">
              {line}
            </span>
          ))}
        </p>
      ))}
    </>
  );
}

export function EntryHistory({ id }: { id: string }) {
  const loaded = useReloadable((signal) => entryChanges(id, signal), id);

  if (loaded.failed) {
    return <p role="alert">The history could not be loaded.</p>;
  }
  return loaded.value ? <HistoryList changes={loaded.value} /> : <p role="status">Loading&hellip;</p>;
}

export function History({ id, open, onToggle }: { id: string; open: boolean; onToggle: () => void }) {
  return (
    <>
      <div className="actions">
        <button type="button" className="linklike" aria-expanded={open} onClick={onToggle}>
          History
        </button>
      </div>
      {open && <EntryHistory id={id} />}
    </>
  );
}
