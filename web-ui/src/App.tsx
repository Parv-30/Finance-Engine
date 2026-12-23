import { useEffect, useState } from 'react';
import { HELD_LIMIT, type Scheme } from './api.ts';
import { Companies } from './Companies.tsx';
import { Funds } from './Funds.tsx';
import { Investments } from './Investments.tsx';
import { Overview } from './Overview.tsx';
import { Review } from './Review.tsx';
import { TopFunds } from './TopFunds.tsx';
import { openCount } from './review.ts';
import { useHeld } from './useHeld.ts';

declare global {
  interface Window {
    toggleTheme: () => string;
  }
}

const PLACES = [
  { hash: '#/', name: 'Overview' },
  { hash: '#/funds', name: 'Funds' },
  { hash: '#/top-funds', name: 'Top funds' },
  { hash: '#/investments', name: 'Investments' },
  { hash: '#/companies', name: 'Companies' },
  { hash: '#/review', name: 'Review' },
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
        ) : place.name === 'Top funds' ? (
          <TopFunds />
        ) : place.name === 'Companies' ? (
          <Companies />
        ) : place.name === 'Review' ? (
          <Review held={held} />
        ) : place.name === 'Investments' ? (
          <Investments />
        ) : (
          <Overview waiting={waiting || null} theme={theme} onOpenFund={setFund} />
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
