import { useState } from 'react';
import { searchSchemes, type Scheme } from './api.ts';
import { describeFund } from './format.ts';
import { useLoad } from './useLoad.ts';

interface Props {
  fund: Scheme | null;
  onPick: (fund: Scheme | null) => void;
}

export function FundPicker({ fund, onPick }: Props) {
  const [text, setText] = useState('');
  const query = text.trim();

  if (fund) {
    return (
      <div className="field">
        <span className="lab">Fund</span>
        <div>{fund.name}</div>
        <div className="lab">{describeFund(fund)}</div>
        <button type="button" className="linklike" onClick={() => onPick(null)}>
          Choose another fund
        </button>
      </div>
    );
  }
  return (
    <div className="field">
      <label className="lab">
        Fund
        <input
          type="text"
          autoComplete="off"
          maxLength={100}
          placeholder="Start typing a fund name, code or ISIN"
          value={text}
          onChange={(event) => setText(event.target.value)}
          // Enter here would otherwise send the form before a fund is chosen.
          onKeyDown={(event) => event.key === 'Enter' && event.preventDefault()}
        />
      </label>
      {query.length >= 2 && (
        <SchemeResults
          query={query}
          onSelect={(chosen) => {
            setText('');
            onPick(chosen);
          }}
        />
      )}
    </div>
  );
}

export function SchemeResults({ query, onSelect }: { query: string; onSelect: (fund: Scheme) => void }) {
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
