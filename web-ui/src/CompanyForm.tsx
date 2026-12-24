import { useState } from 'react';
import { addCompany, updateCompany, type Company } from './api.ts';
import { companyBody, formValues, INDUSTRIES, newIsinRow, removedCodes, STATUSES, type CompanyValues, type IsinRow } from './companies.ts';
import { Shell } from './forms.tsx';

interface CompanyFormProps {
  company?: Company;
  onSaved: () => void;
  onCancel: () => void;
}

export function CompanyForm({ company, ...props }: CompanyFormProps) {
  const [values, setValues] = useState(() => formValues(company));
  const set = (change: Partial<CompanyValues>) => setValues((last) => ({ ...last, ...change }));
  const removed = removedCodes(company, values);

  return (
    <Shell
      title={company ? 'Change company' : 'Add company'}
      saveLabel="Save company"
      check={() => companyBody(values)}
      save={(body) => (company ? updateCompany(company.id, body) : addCompany(body))}
      {...props}
    >
      <div className="pair">
        <label className="field">
          <span className="lab">Company name</span>
          <input
            placeholder="Name as in its annual report"
            maxLength={200}
            autoComplete="off"
            value={values.name}
            onChange={(event) => set({ name: event.target.value })}
          />
        </label>
        <Choice label="Kind of business" choices={INDUSTRIES} value={values.industry} onPick={(industry) => set({ industry })} />
        <Choice label="Status" choices={STATUSES} value={values.status} onPick={(status) => set({ status })} />
        <label className="field">
          <span className="lab">Exchange symbol (optional)</span>
          <input
            maxLength={30}
            autoComplete="off"
            value={values.symbol}
            onChange={(event) => set({ symbol: event.target.value })}
          />
        </label>
      </div>
      <IsinFields rows={values.isins} onChange={(isins) => set({ isins })} />
      {removed.length > 0 && (
        <div className="confirm" role="status">
          <p>
            Saving removes {removed.length === 1 ? 'the share code' : 'the share codes'} {removed.join(', ')} from this
            company. Keep earlier codes if the company has had them: prices are found by every code.
          </p>
        </div>
      )}
      <label className="field">
        <span className="lab">Note (optional)</span>
        <textarea rows={2} maxLength={2000} value={values.note} onChange={(event) => set({ note: event.target.value })} />
      </label>
      <p className="lab">
        A company cannot be deleted. If it leaves the market, change its status; its history is kept.
      </p>
    </Shell>
  );
}

interface ChoiceProps<T extends string> {
  label: string;
  choices: Record<T, string>;
  value: T;
  onPick: (value: T) => void;
}

function Choice<T extends string>({ label, choices, value, onPick }: ChoiceProps<T>) {
  return (
    <label className="field">
      <span className="lab">{label}</span>
      <select value={value} onChange={(event) => onPick(event.target.value as T)}>
        {Object.entries<string>(choices).map(([choice, name]) => (
          <option key={choice} value={choice}>
            {name}
          </option>
        ))}
      </select>
    </label>
  );
}

function IsinFields({ rows, onChange }: { rows: IsinRow[]; onChange: (rows: IsinRow[]) => void }) {
  const set = (index: number, change: Partial<IsinRow>) =>
    onChange(rows.map((row, at) => (at === index ? { ...row, ...change } : row)));
  // A code that was never saved has nothing to lose, so it just goes.
  const remove = (index: number) =>
    rows[index].saved ? set(index, { removed: true }) : onChange(rows.filter((_, at) => at !== index));

  return (
    <>
      {rows.map((row, index) =>
        row.removed ? (
          <div key={index} className="isin">
            <span>
              <s>{row.isin}</s> will be removed
            </span>
            <button type="button" className="linklike" onClick={() => set(index, { removed: false })}>
              Keep it
            </button>
          </div>
        ) : (
          <div key={index} className="isin">
            <label className="field">
              <span className="lab">Share code (ISIN, 12 characters)</span>
              <input
                placeholder="INE000000000"
                maxLength={12}
                autoComplete="off"
                value={row.isin}
                onChange={(event) => set(index, { isin: event.target.value })}
              />
            </label>
            <label className="field">
              <span className="lab">Used from (optional)</span>
              <input
                type="date"
                data-label="Used from"
                value={row.fromDate}
                onChange={(event) => set(index, { fromDate: event.target.value })}
              />
            </label>
            <button type="button" className="linklike" onClick={() => remove(index)}>
              Remove
            </button>
          </div>
        ),
      )}
      <button type="button" className="linklike" onClick={() => onChange([...rows, newIsinRow()])}>
        Add another share code
      </button>
    </>
  );
}
