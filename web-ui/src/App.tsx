import { useEffect, useState } from 'react';
import { HELD_LIMIT, type Scheme } from './api.ts';
import { Funds } from './Funds.tsx';
import { NotBuilt } from './NotBuilt.tsx';
import { Review } from './Review.tsx';
import { openCount } from './review.ts';
import { useHeld } from './useHeld.ts';

declare global {
  interface Window {
    toggleTheme: () => string;
  }
}

const PLACES = [
  { hash: '#/', name: 'Overview', question: 'How am I doing?' },
  { hash: '#/funds', name: 'Funds', question: 'What has a fund\u2019s price done?' },
  { hash: '#/investments', name: 'Investments', question: 'What have I put in?' },
  { hash: '#/review', name: 'Review', question: 'What is waiting for me?' },
];

export function App() {
  const hash = useHash();
  const [theme, setTheme] = useState(() => document.documentElement.dataset.theme ?? 'light');
  // Kept here, so that the fund is still open after a visit to another place.
  const [fund, setFund] = useState<Scheme | null>(null);
  const place = PLACES.find((candidate) => candidate.hash === hash) ?? PLACES[0];
  const held = useHeld(place.name === 'Review');
  const waiting = held.rows && openCount(held.rows, HELD_LIMIT);

  return (
    <>
      <header>
        <div className="wrap bar">
          <span className="brand">Finance Engine</span>
          <nav aria-label="Main">
            {PLACES.map((item) => (
              <a key={item.hash} href={item.hash} aria-current={item === place ? 'page' : undefined}>
                {item.name}
                {item.name === 'Review' && waiting && ` (${waiting})`}
              </a>
            ))}
          </nav>
          <button type="button" className="theme" onClick={() => setTheme(window.toggleTheme())}>
            {theme === 'dark' ? 'Light mode' : 'Dark mode'}
          </button>
        </div>
      </header>
      <main className="wrap">
        {place.name === 'Funds' ? (
          <Funds fund={fund} onSelect={setFund} theme={theme} />
        ) : place.name === 'Review' ? (
          <Review held={held} />
        ) : (
          <NotBuilt name={place.name} question={place.question} />
        )}
      </main>
    </>
  );
}

function useHash(): string {
  const [hash, setHash] = useState(window.location.hash);
  useEffect(() => {
    const update = () => setHash(window.location.hash);
    window.addEventListener('hashchange', update);
    return () => window.removeEventListener('hashchange', update);
  }, []);
  return hash;
}
