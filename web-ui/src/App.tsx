import { useEffect, useState } from 'react';
import { Accuracy } from './Accuracy.tsx';
import { Ask } from './Ask.tsx';
import { HELD_LIMIT, HELD_PRICE_LIMIT, heldPrices, heldStatements, STATEMENT_LIMIT, type Scheme } from './api.ts';
import { Companies } from './Companies.tsx';
import { Engine } from './Engine.tsx';
import { ForYou } from './ForYou.tsx';
import { Funds } from './Funds.tsx';
import { Investments } from './Investments.tsx';
import { Overview } from './Overview.tsx';
import { Review } from './Review.tsx';
import { TopFunds } from './TopFunds.tsx';
import { openRows } from './review.ts';
import { Shortlist } from './Shortlist.tsx';
import { waitingCount } from './stocks.ts';
import { useHeld } from './useHeld.ts';
import { useReloadable } from './usePortfolio.ts';

declare global {
  interface Window {
    toggleTheme: () => string;
  }
}

const PLACES = [
  { hash: '#/', name: 'Overview' },
  { hash: '#/ask', name: 'Ask' },
  { hash: '#/funds', name: 'Funds' },
  { hash: '#/top-funds', name: 'Top funds' },
  { hash: '#/investments', name: 'Investments' },
  { hash: '#/companies', name: 'Companies' },
  { hash: '#/shortlist', name: 'Shortlist' },
  { hash: '#/review', name: 'Review' },
  { hash: '#/engine', name: 'Engine' },
];

export function App() {
  const hash = useHash();
  const [theme, setTheme] = useState(() => document.documentElement.dataset.theme ?? 'light');
  // Kept here, so that the fund is still open after a visit to another place.
  const [fund, setFund] = useState<Scheme | null>(null);
  const [, company = null, below] = /^#\/companies\/([^/]+)(?:\/(explanation|notes|reports(?:\/.*)?))?$/.exec(hash) ?? [];
  const at = company !== null ? '#/companies' : hash === '#/review/accuracy' ? '#/review' : hash;
  const place = PLACES.find((candidate) => candidate.hash === at) ?? PLACES[0];
  // Not in the menu until the page is built.
  const forYou = hash === '#/for-you';
  const held = useHeld(place.name === 'Review');
  // Asked for again on each move, for the count in the menu.
  const statements = useReloadable(heldStatements, place.name);
  const prices = useReloadable(heldPrices, place.name);
  const openPrices = prices.value?.filter((row) => row.resolution === null) ?? [];
  const openNavs = held.rows ? openRows(held.rows).length : 0;
  const waiting = waitingCount([
    { open: openNavs, full: openNavs >= HELD_LIMIT },
    { open: statements.value?.length ?? 0, full: statements.value?.length === STATEMENT_LIMIT },
    { open: openPrices.length, full: openPrices.length >= HELD_PRICE_LIMIT },
  ]);

  return (
    <>
      <header>
        <div className="bar">
          <span className="brand">Parv Finance Gallery</span>
          <nav aria-label="Main">
            {PLACES.map((item) => (
              <a key={item.hash} href={item.hash} aria-current={item === place && !forYou ? 'page' : undefined}>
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
        {forYou ? (
          <ForYou />
        ) : place.name === 'Funds' ? (
          <Funds fund={fund} onSelect={setFund} theme={theme} />
        ) : place.name === 'Top funds' ? (
          <TopFunds />
        ) : place.name === 'Companies' ? (
          <Companies open={company} below={below} heldResults={statements.value?.length ?? null} theme={theme} />
        ) : place.name === 'Shortlist' ? (
          <Shortlist />
        ) : hash === '#/review/accuracy' ? (
          <Accuracy />
        ) : place.name === 'Review' ? (
          <Review held={held} statements={statements} prices={prices} />
        ) : place.name === 'Investments' ? (
          <Investments />
        ) : place.name === 'Ask' ? (
          <Ask />
        ) : place.name === 'Engine' ? (
          <Engine />
        ) : (
          <Overview theme={theme} onOpenFund={setFund} />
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
