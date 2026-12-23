import { useState } from 'react';
import type { Scheme } from './api.ts';
import { FundCard } from './FundCard.tsx';
import { SchemeResults } from './FundPicker.tsx';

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
        <SchemeResults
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
