import { useState } from 'react';
import { searchSchemes, type Scheme } from './api.ts';
import { describeFund } from './format.ts';
import { FundCard } from './FundCard.tsx';
import { useLoad } from './useLoad.ts';

interface Props {
  fund: Scheme | null;
  onSelect: (fund: Scheme) => void;
  theme: string;
}

export function Funds({ fund, onSelect, theme }: Props) {
  const [text, setText] = useState('');
  const query = text.trim();

  return (
    <>
      <h1>Funds</h1>
      <label className="lab" htmlFor="search">
        Search by name, code or ISIN
      </label>
      <input
        id="search"
        type="text"
        autoComplete="off"
        maxLength={100}
        placeholder="Start typing a fund name"
        value={text}
        onChange={(event) => setText(event.target.value)}
      />
      {query.length >= 2 && (
        <Results
          query={query}
          onSelect={(chosen) => {
            setText('');
            onSelect(chosen);
          }}
        />
      )}
      {query.length < 2 && fund && <FundCard key={fund.schemeCode} fund={fund} theme={theme} />}
    </>
  );
}

function Results({ query, onSelect }: { query: string; onSelect: (fund: Scheme) => void }) {
  // The pause stops a request for every key pressed.
  const found = useLoad(query, (signal) => searchSchemes(query, signal), 250);

  if (found.state !== 'done') {
    return (
      <p className="lab" role="status">
        {found.state === 'loading' ? 'Searching\u2026' : 'The search did not work. Reload the page and try again.'}
      </p>
    );
  }
  if (found.value.length === 0) {
    return (
      <p className="lab" role="status">
        No fund matches.
      </p>
    );
  }
  return (
    <ul className="results">
      {found.value.map((scheme) => (
        <li key={scheme.schemeCode}>
          <button type="button" onClick={() => onSelect(scheme)}>
            <span>{scheme.name}</span>
            <span className="lab">{describeFund(scheme)}</span>
          </button>
        </li>
      ))}
    </ul>
  );
}
