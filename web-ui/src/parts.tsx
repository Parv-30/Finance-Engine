import { useState, type ReactNode } from 'react';
import type { Reloadable } from './usePortfolio.ts';

export const Tag = ({ children, kind }: { children: ReactNode; kind?: 'warn' | 'unk' }) => (
  <span className={kind ? `tag ${kind}` : 'tag'}>{children}</span>
);

/** Shows what was loaded, or says that it is on its way or did not come. */
export function Loaded<T>({ from, children }: { from: Reloadable<T>; children: (value: T) => ReactNode }) {
  return (
    <>
      {from.failed && <p role="alert">This could not be loaded. Reload the page and try again.</p>}
      {!from.failed && from.value === null && (
        <p className="lab" role="status">
          Loading&hellip;
        </p>
      )}
      {from.value !== null && children(from.value)}
    </>
  );
}

/** Its contents are only loaded once it has been opened. */
export function Section({ title, hint, children }: { title: string; hint?: string; children: ReactNode }) {
  const [opened, setOpened] = useState(false);
  return (
    <details className="section" onToggle={(event) => event.currentTarget.open && setOpened(true)}>
      <summary>
        {title}
        {hint && <span className="lab">{hint}</span>}
      </summary>
      {opened && <div>{children}</div>}
    </details>
  );
}

export function Help({ about, children }: { about: string; children: ReactNode }) {
  const [shown, setShown] = useState(false);
  return (
    <>
      <button type="button" className="q" aria-label={`What is ${about}?`} aria-expanded={shown} onClick={() => setShown(!shown)}>
        ?
      </button>
      {shown && <span className="help block">{children}</span>}
    </>
  );
}
